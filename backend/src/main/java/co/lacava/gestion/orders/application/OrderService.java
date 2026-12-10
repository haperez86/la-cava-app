package co.lacava.gestion.orders.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.cash.application.CashService;
import co.lacava.gestion.inventory.application.InsufficientStockException;
import co.lacava.gestion.inventory.application.InventoryService;
import co.lacava.gestion.inventory.application.LotAllocation;
import co.lacava.gestion.inventory.domain.MovementType;
import co.lacava.gestion.menu.application.ComboService;
import co.lacava.gestion.menu.application.ComboService.Composition;
import co.lacava.gestion.menu.application.ProductState;
import co.lacava.gestion.menu.application.RecipeService;
import co.lacava.gestion.menu.application.RecipeService.IngredientNeed;
import co.lacava.gestion.notifications.application.NotificationService;
import co.lacava.gestion.menu.domain.Product;
import co.lacava.gestion.menu.infrastructure.ProductRepository;
import co.lacava.gestion.orders.domain.CustomerOrder;
import co.lacava.gestion.orders.domain.OrderItem;
import co.lacava.gestion.orders.domain.OrderItemLot;
import co.lacava.gestion.orders.domain.OrderItemSelection;
import co.lacava.gestion.orders.domain.OrderStateMachine;
import co.lacava.gestion.orders.domain.OrderStatus;
import co.lacava.gestion.orders.infrastructure.CustomerOrderRepository;
import co.lacava.gestion.orders.infrastructure.OrderItemLotRepository;
import co.lacava.gestion.orders.infrastructure.OrderItemRepository;
import co.lacava.gestion.orders.infrastructure.OrderItemSelectionRepository;
import co.lacava.gestion.shared.error.BusinessException;
import co.lacava.gestion.shared.error.FieldError;
import co.lacava.gestion.shared.error.InvalidFieldsException;
import co.lacava.gestion.tables.application.TablePassService;
import co.lacava.gestion.tables.domain.DiningTable;
import co.lacava.gestion.tables.infrastructure.DiningTableRepository;
import co.lacava.gestion.users.domain.AppUser;
import co.lacava.gestion.users.domain.Role;
import co.lacava.gestion.users.infrastructure.AppUserRepository;

/**
 * Pedidos (LCV-HU-10, D37, D38). Al crear: valida, consume los lotes en FEFO con {@link InventoryService#consume}
 * recorriendo los productos en orden ascendente de id (D33), guarda {@code order_item_lot} y deja el pedido en
 * {@code PENDING}, todo en una transacción. Producto no disponible o existencia insuficiente → 422 y no se guarda nada.
 */
@Service
public class OrderService {

    public static final int ITEM_NOTE_MAX = 80;
    /** Tope por ítem: evita desbordes al sumar cantidades del mismo producto y cantidades absurdas. */
    public static final int QUANTITY_MAX = 999;
    public static final int NOTE_MAX = 140;
    public static final String TABLE_REQUIRED = "La mesa es obligatoria.";
    public static final String ITEMS_REQUIRED = "Agrega al menos un producto.";
    public static final String PRODUCT_REQUIRED = "El producto es obligatorio.";
    public static final String QUANTITY_POSITIVE = "La cantidad debe ser un entero mayor que 0.";
    public static final String QUANTITY_TOO_LARGE = "La cantidad es demasiado grande (máximo " + QUANTITY_MAX
            + " por producto).";
    public static final String ITEM_NOTE_TOO_LONG = "La observación del producto admite máximo " + ITEM_NOTE_MAX
            + " caracteres.";
    public static final String NOTE_TOO_LONG = "La observación del pedido admite máximo " + NOTE_MAX + " caracteres.";
    public static final String WAITER_REQUIRED = "Selecciona el mesero.";
    public static final String WAITER_INVALID = "El mesero no existe o no está activo.";
    public static final String SCAN_AGAIN = "Escanea de nuevo el QR de la mesa.";
    public static final String TABLE_NOT_FOUND = "La mesa no existe.";
    public static final String TAB_CLOSED = "La cuenta ya fue cobrada.";
    public static final String ORDER_NOT_FOUND = "El pedido no existe.";
    public static final String PRODUCT_NOT_FOUND = "El producto no existe.";
    public static final String PRODUCT_NOT_SELLABLE = "Este producto no se vende en el menú.";
    public static final String SELECTION_GROUP_REQUIRED = "El grupo de la opción elegida es obligatorio.";
    public static final String SELECTION_OPTION_REQUIRED = "El producto de la opción elegida es obligatorio.";
    public static final int CANCEL_REASON_MAX = 120;
    public static final String CANCEL_REASON_REQUIRED = "El motivo de cancelación es obligatorio.";
    public static final String CANCEL_REASON_TOO_LONG = "El motivo admite máximo " + CANCEL_REASON_MAX
            + " caracteres.";
    public static final String ONLY_READY_NOTIFIABLE = "Solo se puede reenviar el aviso de un pedido listo.";
    private static final List<OrderStatus> MINE_STATUSES = List.of(OrderStatus.PENDING, OrderStatus.IN_PREPARATION,
            OrderStatus.READY);
    public static final String ONLY_PENDING_CANCELLABLE = "Solo se puede cancelar un pedido pendiente.";

    private final CustomerOrderRepository orders;
    private final OrderItemRepository items;
    private final OrderItemLotRepository itemLots;
    private final DiningTableRepository tables;
    private final AppUserRepository users;
    private final ProductRepository products;
    private final InventoryService inventory;
    private final TablePassService passes;
    private final OrderViews views;
    private final Clock clock;
    private final CashService cash;
    private final ApplicationEventPublisher events;
    private final NotificationService notifications;
    private final RecipeService recipes;
    private final ComboService combos;
    private final OrderItemSelectionRepository selectionsRepo;

    public OrderService(CustomerOrderRepository orders, OrderItemRepository items, OrderItemLotRepository itemLots,
            DiningTableRepository tables, AppUserRepository users, ProductRepository products,
            InventoryService inventory, TablePassService passes, OrderViews views, Clock clock,
            ApplicationEventPublisher events, NotificationService notifications, CashService cash,
            RecipeService recipes, ComboService combos, OrderItemSelectionRepository selectionsRepo) {
        this.combos = combos;
        this.selectionsRepo = selectionsRepo;
        this.cash = cash;
        this.recipes = recipes;
        this.events = events;
        this.notifications = notifications;
        this.orders = orders;
        this.items = items;
        this.itemLots = itemLots;
        this.tables = tables;
        this.users = users;
        this.products = products;
        this.inventory = inventory;
        this.passes = passes;
        this.views = views;
        this.clock = clock;
    }

    /**
     * Crea un pedido en {@code PENDING} (CA2–CA5).
     * <ul>
     * <li>Mesero: queda asignado (se ignora {@code waiterId}) y {@code tableCode} debe ser un comprobante de mesa
     * válido de esa mesa, emitido para él y vigente (D37); si no, 403.</li>
     * <li>Cajero/Administrador: {@code waiterId} obligatorio y de un mesero activo (400); la mesa debe existir (404) y
     * estar activa (422).</li>
     * </ul>
     *
     * @param actorId usuario que registra el pedido ({@code created_by} y usuario de los movimientos)
     * @param actorRole su rol
     */
    @Transactional
    public OrderView create(NewOrder request, long actorId, Role actorRole) {
        Normalized data = validate(request, actorRole);
        // Orden único de bloqueos (S16): consultivo de pedidos (COMPARTIDO aquí; exclusivo en abrir/cerrar caja) → turno de
        // caja (exclusivo en cobro/cierre/movimiento/conteo) → dining_table → pedidos abiertos → producto → lotes. El
        // consultivo va primero y antes de asignar createdAt: el cierre espera a este pedido y uno posterior ya no
        // encuentra turno abierto, aunque no haya turno abierto al empezar.
        cash.lockOrdersShared();
        // Después se bloquea la mesa/cuenta: así un cobro simultáneo no deja un pedido sobre una cuenta cobrada.
        DiningTable table;
        long waiterId;
        if (actorRole == Role.WAITER) {
            table = tables.findByIdForUpdate(data.tableId)
                    .filter(t -> t.isTab() || passes.verify(request.tableCode(), t, actorId))
                    .orElseThrow(() -> new BusinessException(HttpStatus.FORBIDDEN, SCAN_AGAIN));
            waiterId = actorId;
        } else if (actorRole == Role.ADMIN || actorRole == Role.CASHIER) {
            waiterId = activeWaiter(request.waiterId()).getId();
            table = tables.findByIdForUpdate(data.tableId)
                    .orElseThrow(() -> BusinessException.notFound(TABLE_NOT_FOUND));
            if (!table.isActive()) {
                throw BusinessException.rule("La mesa " + table.displayNumber() + " está inactiva.");
            }
        } else {
            throw new AccessDeniedException("Rol sin permiso para crear pedidos: " + actorRole);
        }
        if (table.isClosed()) {
            throw BusinessException.conflict(TAB_CLOSED);
        }

        // Cantidad pedida por producto de las líneas, en orden ascendente de productId (D33).
        TreeMap<Long, Integer> wanted = new TreeMap<>();
        for (Line line : data.lines) {
            wanted.merge(line.productId, line.quantity, Math::addExact);
        }
        Map<Long, Product> productById = new HashMap<>(products.findAllById(wanted.keySet()).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity())));
        for (Long productId : wanted.keySet()) {
            if (!productById.containsKey(productId)) {
                throw BusinessException.notFound(PRODUCT_NOT_FOUND);
            }
        }
        for (Product product : productById.values()) {
            if (!product.isSellable()) {
                throw BusinessException.conflict(PRODUCT_NOT_SELLABLE);
            }
        }

        // Combos (P7): selecciones por línea y productos que aportan (componentes fijos y opciones elegidas).
        Map<Long, Composition> compositions = combos.compositionsOf(wanted.keySet());
        List<List<Chosen>> chosenByLine = new ArrayList<>(data.lines.size());
        Map<Long, Product> comboOfPart = new HashMap<>();
        Set<Long> partIds = new TreeSet<>();
        for (Line line : data.lines) {
            Product combo = productById.get(line.productId);
            Composition composition = compositions.get(combo.getId());
            List<Chosen> chosen = resolveSelections(combo, composition, line.selections);
            chosenByLine.add(chosen);
            if (composition != null) {
                for (ComboService.ComponentRef component : composition.components()) {
                    partIds.add(component.productId());
                    comboOfPart.putIfAbsent(component.productId(), combo);
                }
                for (Chosen choice : chosen) {
                    partIds.add(choice.productId());
                    comboOfPart.putIfAbsent(choice.productId(), combo);
                }
            }
        }
        partIds.removeAll(productById.keySet());
        if (!partIds.isEmpty()) {
            products.findAllById(partIds).forEach(p -> productById.put(p.getId(), p));
        }
        for (Map.Entry<Long, Product> entry : comboOfPart.entrySet()) {
            Product part = productById.get(entry.getKey());
            if (!part.isSellable()) {
                throw partNotSellable(entry.getValue(), part);
            }
        }

        // Recetas (P6) de todo lo que se consume directo o por receta; sin receta, nada cambia (D82).
        Map<Long, List<IngredientNeed>> recipeOf = recipes.recipesOf(productById.keySet());
        Map<Long, Product> ingredientById = recipeOf.isEmpty() ? Map.of() : ingredientsOf(recipeOf);

        // D83: un producto marcado «requiere receta» sin líneas de receta no se vende (directo, componente u opción
        // elegida); nada se guarda ni se consume porque se valida antes de crear el pedido.
        for (int i = 0; i < data.lines.size(); i++) {
            Product combo = productById.get(data.lines.get(i).productId);
            requireRecipeConfigured(null, combo, recipeOf);
            Composition composition = compositions.get(combo.getId());
            if (composition != null) {
                for (ComboService.ComponentRef component : composition.components()) {
                    requireRecipeConfigured(combo, productById.get(component.productId()), recipeOf);
                }
            }
            for (Chosen choice : chosenByLine.get(i)) {
                requireRecipeConfigured(combo, productById.get(choice.productId()), recipeOf);
            }
        }

        // Demanda aplanada: por ítem, una sola entrada por producto consumido (suma de todo lo que lo usa), para no
        // repartir dos veces el mismo lote al mismo ítem (PK de order_item_lot) y consumir una vez por producto.
        Flattened flat = new Flattened();
        List<Map<Long, Acc>> needByLine = new ArrayList<>(data.lines.size());
        try {
            for (int i = 0; i < data.lines.size(); i++) {
                Line line = data.lines.get(i);
                Product combo = productById.get(line.productId);
                Map<Long, Acc> need = new LinkedHashMap<>();
                flat.addPart(need, combo, line.quantity, recipeOf);
                Composition composition = compositions.get(combo.getId());
                if (composition != null) {
                    for (ComboService.ComponentRef component : composition.components()) {
                        flat.addPart(need, productById.get(component.productId()),
                                Math.multiplyExact(line.quantity, component.quantity()), recipeOf);
                    }
                }
                for (Chosen choice : chosenByLine.get(i)) {
                    flat.addPart(need, productById.get(choice.productId()), line.quantity, recipeOf);
                }
                needByLine.add(need);
            }
        } catch (ArithmeticException e) {
            throw BusinessException.rule(QUANTITY_TOO_LARGE);
        }
        checkAvailability(productById, flat.direct, comboOfPart);
        checkIngredientAvailability(flat, ingredientById);

        CustomerOrder order = orders.save(new CustomerOrder(table.getId(), waiterId, actorId, data.note,
                clock.instant()));
        List<OrderItem> saved = new ArrayList<>(data.lines.size());
        for (int i = 0; i < data.lines.size(); i++) {
            Line line = data.lines.get(i);
            Product product = productById.get(line.productId);
            OrderItem item = items.save(new OrderItem(order.getId(), product.getId(), product.getName(),
                    product.getPrice(), line.quantity, line.note));
            saved.add(item);
            List<Chosen> chosen = chosenByLine.get(i);
            if (!chosen.isEmpty()) {
                selectionsRepo.saveAll(chosen.stream().map(c -> new OrderItemSelection(item.getId(), c.groupName(),
                        c.productId(), productById.get(c.productId()).getName(), c.sortOrder())).toList());
            }
        }

        // Demanda por producto a consumir (directos con control + insumos de recetas), en orden ascendente de productId
        // (D33), con la parte de cada ítem para repartir los lotes en order_item_lot.
        TreeMap<Long, List<ItemNeed>> needs = new TreeMap<>();
        for (int i = 0; i < saved.size(); i++) {
            for (Map.Entry<Long, Acc> entry : needByLine.get(i).entrySet()) {
                needs.computeIfAbsent(entry.getKey(), k -> new ArrayList<>())
                        .add(new ItemNeed(saved.get(i), entry.getValue().quantity, entry.getValue().source));
            }
        }
        for (Map.Entry<Long, List<ItemNeed>> entry : needs.entrySet()) {
            long consumedId = entry.getKey();
            int total = entry.getValue().stream().mapToInt(ItemNeed::quantity).reduce(0, Math::addExact);
            List<LotAllocation> allocations;
            try {
                allocations = inventory.consume(consumedId, total, MovementType.SALE, null, actorId, order.getId());
            } catch (InsufficientStockException e) {
                // Otra mesa consumió antes (o el vigente cambió tras la verificación): se revierte todo.
                throw notEnoughFor(consumedId, e.getAvailable(), total, entry.getValue(), productById, ingredientById);
            }
            itemLots.saveAll(distributeNeeds(entry.getValue(), allocations));
        }
        notifications.notifyOrderCreated(order.getId(), table.displayNumber(), table.accountLabel());
        events.publishEvent(changed(order));
        return views.of(order);
    }

    /**
     * Cancela un pedido {@code PENDING} con motivo (LCV-HU-11, D39). Motivo recortado de 1 a 120 caracteres (400 en
     * {@code reason}); inexistente → 404; fuera de {@code PENDING} → 409. La transición solo pasa por
     * {@link OrderStateMachine} y la devolución, por {@link InventoryService}, a los lotes exactos de
     * {@code order_item_lot} (un movimiento por lote), todo en una transacción.
     */
    @Transactional
    public OrderView cancel(long id, String reason, long actorId) {
        String trimmed = reason == null ? "" : reason.trim();
        if (trimmed.isEmpty()) {
            throw new InvalidFieldsException(List.of(new FieldError("reason", CANCEL_REASON_REQUIRED)));
        }
        if (trimmed.length() > CANCEL_REASON_MAX) {
            throw new InvalidFieldsException(List.of(new FieldError("reason", CANCEL_REASON_TOO_LONG)));
        }
        // Mismo orden único: consultivo de pedidos (compartido) → pedido. Cancelar cambia las cuentas abiertas, así que
        // abrir/cerrar caja debe esperarlo (S16).
        cash.lockOrdersShared();
        // Bloquea la fila antes de validar el estado: serializa cancelar vs cobrar y cancelar vs cancelar.
        CustomerOrder order = orders.findByIdForUpdate(id)
                .orElseThrow(() -> BusinessException.notFound(ORDER_NOT_FOUND));
        if (order.getStatus() != OrderStatus.PENDING) {
            throw BusinessException.conflict(ONLY_PENDING_CANCELLABLE);
        }
        OrderStateMachine.transition(order, OrderStatus.CANCELLED, clock.instant(), trimmed);
        // Si otra petición cambió el pedido (@Version), falla aquí y no se devuelve nada.
        orders.saveAndFlush(order);
        Map<Long, Integer> byLot = new TreeMap<>();
        for (OrderItemLot used : itemLots.findByOrderId(order.getId())) {
            byLot.merge(used.getLotId(), used.getQuantity(), Math::addExact);
        }
        inventory.returnToLots(order.getId(), byLot, actorId);
        events.publishEvent(changed(order));
        return views.of(order);
    }

    /** Preparación inicia el pedido: {@code PENDING → IN_PREPARATION} con {@code started_at} (LCV-HU-12, D40). */
    @Transactional
    public OrderView start(long id) {
        return advance(id, OrderStatus.IN_PREPARATION);
    }

    /**
     * El mesero (solo su pedido; ajeno → 404, D38), Preparación o el administrador lo marca listo:
     * {@code PENDING | IN_PREPARATION → READY} con {@code ready_at} y {@code order-changed} (HU-36, D63). Ya no crea
     * el aviso "pedido listo" al mesero.
     */
    @Transactional
    public OrderView ready(long id, long actorId, Role actorRole) {
        CustomerOrder order = orders.findById(id)
                .filter(o -> actorRole != Role.WAITER || o.getWaiterId() == actorId)
                .orElseThrow(() -> BusinessException.notFound(ORDER_NOT_FOUND));
        return advance(order.getId(), OrderStatus.READY);
    }

    /** Preparación reenvía el aviso: solo en {@code READY} (si no, 409); crea un aviso nuevo igual (CA4, D42). */
    @Transactional
    public void notifyAgain(long id) {
        CustomerOrder order = orders.findById(id).orElseThrow(() -> BusinessException.notFound(ORDER_NOT_FOUND));
        if (order.getStatus() != OrderStatus.READY) {
            throw BusinessException.conflict(ONLY_READY_NOTIFIABLE);
        }
        DiningTable table = tables.findById(order.getTableId()).orElseThrow();
        notifications.notifyOrderReady(order.getWaiterId(), order.getId(), table.displayNumber(),
                table.accountLabel());
    }

    /**
     * El mesero (solo su pedido; ajeno → 404, D38) o el administrador entrega: {@code READY → DELIVERED} con
     * {@code delivered_at}, marca leídos los avisos del pedido y emite {@code order-changed} (CA3, D42).
     */
    @Transactional
    public OrderView deliver(long id, long actorId, Role actorRole) {
        CustomerOrder order = orders.findById(id)
                .filter(o -> actorRole != Role.WAITER || o.getWaiterId() == actorId)
                .orElseThrow(() -> BusinessException.notFound(ORDER_NOT_FOUND));
        OrderView view = advance(order.getId(), OrderStatus.DELIVERED);
        notifications.markOrderRead(order.getId());
        // HU-38 CA2: si con este quedan entregados todos los pedidos abiertos de la cuenta, avisa a Cajero y Admin.
        if (!orders.existsByTableIdAndStatusIn(order.getTableId(), MINE_STATUSES)) {
            DiningTable table = tables.findById(order.getTableId()).orElseThrow();
            notifications.notifyAccountReady(order.getId(), table.displayNumber(), table.accountLabel());
        }
        return view;
    }

    /** Pedidos propios del mesero aún no entregados ({@code PENDING}, {@code IN_PREPARATION}, {@code READY}). */
    @Transactional(readOnly = true)
    public List<OrderView> mine(long waiterId) {
        return views.of(orders.findByWaiterIdAndStatusInOrderByCreatedAtAscIdAsc(waiterId, MINE_STATUSES));
    }

    /** Transición solo por {@link OrderStateMachine}: inválida → 409, inexistente → 404, conflicto de versión → 409. */
    private OrderView advance(long id, OrderStatus to) {
        CustomerOrder order = orders.findById(id).orElseThrow(() -> BusinessException.notFound(ORDER_NOT_FOUND));
        OrderStateMachine.transition(order, to, clock.instant(), null);
        orders.saveAndFlush(order);
        events.publishEvent(changed(order));
        return views.of(order);
    }

    /**
     * Cobro (D46): bloquea y devuelve los pedidos abiertos de la mesa (vacío si no tiene). Los mantiene bloqueados
     * hasta el commit de la transacción del cobro. Solo lo llama {@code BillingService.pay}, con el turno de caja
     * ya bloqueado.
     */
    @Transactional
    public List<OrderView> lockOpenOrders(long tableId) {
        return views.of(orders.findForUpdateByTableAndStatus(tableId, OrderStatus.OPEN));
    }

    /**
     * Cobro (D46): pasa a CLOSED (por {@link OrderStateMachine}) exactamente los pedidos ya bloqueados y facturados
     * por {@link #lockOpenOrders}, los enlaza con la factura y publica order-changed por pedido (se entrega solo si
     * la transacción se confirma). Un pedido creado después del bloqueo no se toca y queda abierto. Solo lo llama
     * {@code BillingService.pay}, en la misma transacción y con el turno de caja bloqueado.
     */
    @Transactional
    public void closeOrders(List<Long> orderIds, long billId) {
        Instant now = clock.instant();
        for (CustomerOrder order : orders.findAllById(orderIds)) {
            OrderStateMachine.transition(order, OrderStatus.CLOSED, now, null);
            order.assignBill(billId);
            orders.saveAndFlush(order);
            events.publishEvent(changed(order));
        }
        // HU-38: la cuenta cobrada ya no está "lista para cobrar": se leen los avisos de sus pedidos.
        notifications.markOrdersRead(orderIds);
    }

    /** {@code order-changed} (HU-13): llega a los conectados solo si la transacción se confirma. */
    private static OrderChanged changed(CustomerOrder order) {
        return new OrderChanged(order.getId(), order.getTableId(), order.getStatus());
    }

    /** {@code true} si ya hay algún pedido (idempotencia de los datos de ejemplo). */
    @Transactional(readOnly = true)
    public boolean hasAny() {
        return orders.count() > 0;
    }

    /** Pedido por id. El mesero solo ve los suyos: uno ajeno responde 404, igual que uno inexistente. */
    @Transactional(readOnly = true)
    public OrderView get(long id, long actorId, Role actorRole) {
        CustomerOrder order = orders.findById(id)
                .filter(o -> actorRole != Role.WAITER || o.getWaiterId() == actorId)
                .orElseThrow(() -> BusinessException.notFound(ORDER_NOT_FOUND));
        return views.of(order);
    }

    /**
     * Reparte, en orden FEFO, las asignaciones de lote de un producto entre sus ítems (en el orden del pedido):
     * cada ítem toma lo que le falta del lote en curso y sigue con el siguiente. Cada ítem necesita su propia
     * cantidad del producto (su cantidad, o cantidad × línea de receta si el producto es un insumo).
     */
    static List<OrderItemLot> distributeNeeds(List<ItemNeed> needs, List<LotAllocation> allocations) {
        Map<String, OrderItemLot> result = new LinkedHashMap<>();
        int lotIndex = 0;
        int leftInLot = allocations.isEmpty() ? 0 : allocations.getFirst().quantity();
        for (ItemNeed need : needs) {
            int pending = need.quantity();
            while (pending > 0) {
                while (leftInLot == 0) {
                    lotIndex++;
                    leftInLot = allocations.get(lotIndex).quantity();
                }
                int taken = Math.min(pending, leftInLot);
                Long lotId = allocations.get(lotIndex).lotId();
                Long itemId = need.item().getId();
                result.merge(itemId + ":" + lotId, new OrderItemLot(itemId, lotId, taken),
                        (a, b) -> new OrderItemLot(a.getOrderItemId(), a.getLotId(), a.getQuantity() + b.getQuantity()));
                pending -= taken;
                leftInLot -= taken;
            }
        }
        return new ArrayList<>(result.values());
    }

    /** Producto directo con control de existencias: cada ítem necesita su propia cantidad. */
    static List<OrderItemLot> distribute(List<OrderItem> itemsOfProduct, List<LotAllocation> allocations) {
        return distributeNeeds(itemsOfProduct.stream().map(i -> new ItemNeed(i, i.getQuantity(), null)).toList(),
                allocations);
    }

    /** Cantidad de un producto a consumir que necesita un ítem; {@code source} es la preparación que la origina. */
    record ItemNeed(OrderItem item, int quantity, Product source) {
    }

    private Map<Long, Product> ingredientsOf(Map<Long, List<IngredientNeed>> recipeOf) {
        List<Long> ids = recipeOf.values().stream().flatMap(List::stream).map(IngredientNeed::ingredientId).distinct()
                .toList();
        return products.findAllById(ids).stream().collect(Collectors.toMap(Product::getId, Function.identity()));
    }

    /**
     * Verificación previa (sin bloquear ni cargar lotes) de los insumos de las recetas, con la demanda sumada por
     * insumo; la definitiva la hace {@code consume}. Mensaje: insumo, preparación, necesario y disponible (S6).
     */
    private void checkIngredientAvailability(Flattened flat, Map<Long, Product> ingredientById) {
        if (flat.ingredient.isEmpty()) {
            return;
        }
        TreeMap<Long, Integer> demand = new TreeMap<>(flat.ingredient);
        // Un insumo que también se consume directo suma esa cantidad.
        for (Long ingredientId : demand.keySet()) {
            Integer direct = flat.direct.get(ingredientId);
            if (direct != null) {
                demand.merge(ingredientId, direct, Math::addExact);
            }
        }
        Map<Long, Integer> available = inventory.availableByProduct(demand.keySet());
        for (Map.Entry<Long, Integer> entry : demand.entrySet()) {
            int stock = available.getOrDefault(entry.getKey(), 0);
            if (entry.getValue() > stock) {
                throw ingredientShort(ingredientById.get(entry.getKey()), flat.ingredientSource.get(entry.getKey()),
                        entry.getValue(), stock);
            }
        }
    }

    /** Opción elegida de un grupo, ya validada. */
    private record Chosen(String groupName, Long productId, int sortOrder) {
    }

    /** Cantidad de un producto consumido que necesita un ítem y la preparación (o producto) que la origina. */
    private record Acc(int quantity, Product source) {
    }

    /** Demanda aplanada del pedido: directa, por receta, y la preparación de menor id que usa cada insumo. */
    private static final class Flattened {
        final TreeMap<Long, Integer> direct = new TreeMap<>();
        final TreeMap<Long, Integer> ingredient = new TreeMap<>();
        final TreeMap<Long, Product> ingredientSource = new TreeMap<>();

        /** Suma lo que aporta {@code part} ({@code quantity} unidades) a lo que consume el ítem, por producto. */
        void addPart(Map<Long, Acc> itemNeed, Product part, int quantity, Map<Long, List<IngredientNeed>> recipeOf) {
            if (part.isTracksStock()) {
                itemNeed.merge(part.getId(), new Acc(quantity, part),
                        (a, b) -> new Acc(Math.addExact(a.quantity(), b.quantity()), a.source()));
                direct.merge(part.getId(), quantity, Math::addExact);
            }
            for (IngredientNeed line : recipeOf.getOrDefault(part.getId(), List.of())) {
                int needed = Math.multiplyExact(quantity, line.quantity());
                itemNeed.merge(line.ingredientId(), new Acc(needed, part),
                        (a, b) -> new Acc(Math.addExact(a.quantity(), b.quantity()), a.source()));
                ingredient.merge(line.ingredientId(), needed, Math::addExact);
                ingredientSource.merge(line.ingredientId(), part, (a, b) -> a.getId() <= b.getId() ? a : b);
            }
        }
    }

    /** Falla definitiva de {@code consume}: mensaje de insumo si lo necesitan recetas, el de siempre si es directo. */
    private static BusinessException notEnoughFor(long consumedId, int available, int total, List<ItemNeed> needs,
            Map<Long, Product> productById, Map<Long, Product> ingredientById) {
        Product direct = productById.get(consumedId);
        if (direct != null && direct.isTracksStock() && needs.stream().anyMatch(n -> n.source().getId() == consumedId)) {
            return notEnough(direct, available);
        }
        Product ingredient = ingredientById.get(consumedId);
        return ingredientShort(ingredient, needs.getFirst().source(), total, available);
    }

    private static BusinessException ingredientShort(Product ingredient, Product preparation, int needed,
            int available) {
        Map<String, Object> properties = problemProperties(ingredient, available, null);
        properties.put("preparationId", preparation.getId());
        properties.put("preparationName", preparation.getName());
        properties.put("required", needed);
        return new BusinessException(HttpStatus.UNPROCESSABLE_CONTENT,
                "No hay suficiente de " + ingredient.getName() + " para " + preparation.getName() + ": se necesitan "
                        + needed + " " + ingredient.getControlUnit() + " y hay " + available + ".",
                properties);
    }

    /**
     * CA2: producto retirado o fuera de temporada, o cantidad directa mayor que la vigente → 422 con el producto y lo
     * disponible. Revisa los productos de las líneas y los de los combos (componentes y opciones elegidas); a estos
     * últimos los nombra con su combo. Verificación previa sin bloqueo (no carga lotes); la definitiva la hace
     * {@code consume}.
     */
    private void checkAvailability(Map<Long, Product> productById, Map<Long, Integer> directDemand,
            Map<Long, Product> comboOfPart) {
        Map<Long, Integer> available = inventory.availableByProduct(productById.keySet());
        LocalDate today = inventory.today();
        for (Product product : new TreeMap<>(productById).values()) {
            int stock = available.getOrDefault(product.getId(), 0);
            // Sin control de existencias: existencia ilimitada, solo cuentan activo y temporada.
            boolean unlimited = !product.isTracksStock();
            ProductState state = ProductState.of(product.isActive(), product.getSeasonUntil(), today,
                    unlimited ? 1 : stock);
            if (state == ProductState.INACTIVE || state == ProductState.OUT_OF_SEASON) {
                Product combo = comboOfPart.get(product.getId());
                throw combo != null ? partUnavailable(combo, product, stock, state) : unavailable(product, stock, state);
            }
            if (!unlimited && directDemand.getOrDefault(product.getId(), 0) > stock) {
                throw notEnough(product, stock);
            }
        }
    }

    /** D83: 422 si {@code part} exige receta y no tiene ninguna línea; {@code combo} (si hay) se nombra en el mensaje. */
    private static void requireRecipeConfigured(Product combo, Product part,
            Map<Long, List<IngredientNeed>> recipeOf) {
        if (!part.isRequiresRecipe() || !recipeOf.getOrDefault(part.getId(), List.of()).isEmpty()) {
            return;
        }
        Map<String, Object> properties = problemProperties(part, 0, "Requiere receta");
        String message = "«" + part.getName() + "» requiere receta y no tiene una configurada: no se puede vender.";
        if (combo != null) {
            properties.put("comboId", combo.getId());
            properties.put("comboName", combo.getName());
            message = "No se puede pedir «" + combo.getName() + "»: «" + part.getName()
                    + "» requiere receta y no tiene una configurada.";
        }
        throw new BusinessException(HttpStatus.UNPROCESSABLE_CONTENT, message, properties);
    }

    private static BusinessException partNotSellable(Product combo, Product part) {
        Map<String, Object> properties = problemProperties(part, 0, PRODUCT_NOT_SELLABLE);
        properties.put("comboId", combo.getId());
        properties.put("comboName", combo.getName());
        return new BusinessException(HttpStatus.UNPROCESSABLE_CONTENT,
                combo.getName() + " no se puede pedir: «" + part.getName() + "» no se vende en el menú.", properties);
    }

    private static BusinessException partUnavailable(Product combo, Product part, int available, ProductState state) {
        Map<String, Object> properties = problemProperties(part, available, state.blockReason());
        properties.put("comboId", combo.getId());
        properties.put("comboName", combo.getName());
        return new BusinessException(HttpStatus.UNPROCESSABLE_CONTENT, combo.getName() + " no se puede pedir: «"
                + part.getName() + "» no está disponible (" + state.blockReason() + ").", properties);
    }

    /**
     * P7: valida las selecciones de una línea contra la configuración vigente del combo (422) y las devuelve en el
     * orden de los grupos: exactamente una por grupo, y cada una entre las opciones activas de su grupo.
     */
    private static List<Chosen> resolveSelections(Product combo, Composition composition,
            List<NewOrder.Selection> given) {
        List<ComboService.GroupRef> groups = composition == null ? List.of() : composition.groups();
        if (groups.isEmpty()) {
            if (!given.isEmpty()) {
                throw BusinessException.rule("«" + combo.getName() + "» no tiene opciones para elegir.");
            }
            return List.of();
        }
        Map<Long, ComboService.GroupRef> groupById = groups.stream()
                .collect(Collectors.toMap(ComboService.GroupRef::id, Function.identity()));
        Map<Long, Long> choiceByGroup = new HashMap<>();
        for (NewOrder.Selection selection : given) {
            ComboService.GroupRef group = groupById.get(selection.groupId());
            if (group == null) {
                throw BusinessException.rule("El grupo de opciones elegido no pertenece a «" + combo.getName() + "».");
            }
            if (choiceByGroup.containsKey(group.id())) {
                throw BusinessException.rule("El grupo «" + group.name() + "» de «" + combo.getName()
                        + "» está repetido en la selección.");
            }
            if (!group.activeOptionIds().contains(selection.productId())) {
                throw BusinessException.rule("La opción elegida no está disponible en el grupo «" + group.name()
                        + "» de «" + combo.getName() + "».");
            }
            choiceByGroup.put(group.id(), selection.productId());
        }
        List<Chosen> chosen = new ArrayList<>(groups.size());
        for (int i = 0; i < groups.size(); i++) {
            ComboService.GroupRef group = groups.get(i);
            Long optionId = choiceByGroup.get(group.id());
            if (optionId == null) {
                throw BusinessException.rule("Elige una opción del grupo «" + group.name() + "» de «"
                        + combo.getName() + "».");
            }
            chosen.add(new Chosen(group.name(), optionId, i));
        }
        return chosen;
    }

    private AppUser activeWaiter(Long waiterId) {
        return users.findById(waiterId)
                .filter(AppUser::isActive)
                .filter(u -> u.getRole() == Role.WAITER)
                .orElseThrow(() -> new InvalidFieldsException(List.of(new FieldError("waiterId", WAITER_INVALID))));
    }

    /** CA3 y validación de forma: 400 con {@code errors[]} por campo; recorta las observaciones. */
    private static Normalized validate(NewOrder request, Role actorRole) {
        List<FieldError> errors = new ArrayList<>();
        if (request.tableId() == null) {
            errors.add(new FieldError("tableId", TABLE_REQUIRED));
        }
        if (actorRole != Role.WAITER && request.waiterId() == null) {
            errors.add(new FieldError("waiterId", WAITER_REQUIRED));
        }
        List<Line> lines = new ArrayList<>();
        if (request.items() == null || request.items().isEmpty()) {
            errors.add(new FieldError("items", ITEMS_REQUIRED));
        } else {
            for (int i = 0; i < request.items().size(); i++) {
                NewOrder.Item item = request.items().get(i);
                String prefix = "items[" + i + "].";
                if (item == null) {
                    errors.add(new FieldError("items[" + i + "]", PRODUCT_REQUIRED));
                    continue;
                }
                if (item.productId() == null) {
                    errors.add(new FieldError(prefix + "productId", PRODUCT_REQUIRED));
                }
                if (item.quantity() == null || item.quantity() <= 0) {
                    errors.add(new FieldError(prefix + "quantity", QUANTITY_POSITIVE));
                } else if (item.quantity() > QUANTITY_MAX) {
                    errors.add(new FieldError(prefix + "quantity", QUANTITY_TOO_LARGE));
                }
                String note = trimToNull(item.note());
                if (note != null && note.length() > ITEM_NOTE_MAX) {
                    errors.add(new FieldError(prefix + "note", ITEM_NOTE_TOO_LONG));
                }
                List<NewOrder.Selection> selections = new ArrayList<>();
                List<NewOrder.Selection> given = item.selections() == null ? List.of() : item.selections();
                for (int j = 0; j < given.size(); j++) {
                    NewOrder.Selection s = given.get(j);
                    String sp = prefix + "selections[" + j + "].";
                    if (s == null || s.groupId() == null) {
                        errors.add(new FieldError(sp + "groupId", SELECTION_GROUP_REQUIRED));
                    } else if (s.productId() == null) {
                        errors.add(new FieldError(sp + "productId", SELECTION_OPTION_REQUIRED));
                    } else {
                        selections.add(s);
                    }
                }
                lines.add(new Line(item.productId(), item.quantity() == null ? 0 : item.quantity(), note, selections));
            }
        }
        String note = trimToNull(request.note());
        if (note != null && note.length() > NOTE_MAX) {
            errors.add(new FieldError("note", NOTE_TOO_LONG));
        }
        if (!errors.isEmpty()) {
            throw new InvalidFieldsException(errors);
        }
        return new Normalized(request.tableId(), lines, note);
    }

    private static BusinessException notEnough(Product product, int available) {
        return new BusinessException(HttpStatus.UNPROCESSABLE_CONTENT,
                "No hay suficiente " + product.getName() + ": disponibles " + available + ".",
                problemProperties(product, available, null));
    }

    private static BusinessException unavailable(Product product, int available, ProductState state) {
        return new BusinessException(HttpStatus.UNPROCESSABLE_CONTENT,
                product.getName() + " no está disponible: " + state.blockReason() + ".",
                problemProperties(product, available, state.blockReason()));
    }

    private static Map<String, Object> problemProperties(Product product, int available, String reason) {
        Map<String, Object> properties = new HashMap<>();
        properties.put("productId", product.getId());
        properties.put("productName", product.getName());
        properties.put("available", available);
        if (reason != null) {
            properties.put("reason", reason);
        }
        return properties;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private record Line(Long productId, int quantity, String note, List<NewOrder.Selection> selections) {
    }

    private record Normalized(Long tableId, List<Line> lines, String note) {
    }
}
