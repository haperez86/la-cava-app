package co.lacava.gestion.inventory.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.inventory.domain.MovementType;
import co.lacava.gestion.inventory.domain.OutputType;
import co.lacava.gestion.inventory.domain.StockLot;
import co.lacava.gestion.inventory.domain.StockMovement;
import co.lacava.gestion.inventory.infrastructure.OutputTypeRepository;
import co.lacava.gestion.inventory.infrastructure.StockLotRepository;
import co.lacava.gestion.inventory.infrastructure.StockMovementRepository;
import co.lacava.gestion.menu.domain.Product;
import co.lacava.gestion.menu.infrastructure.ProductRepository;
import co.lacava.gestion.shared.error.BusinessException;
import co.lacava.gestion.shared.error.FieldError;
import co.lacava.gestion.shared.error.InvalidFieldsException;

/**
 * Único punto que crea, consume o da de baja lotes; cada cambio registra su movimiento en la misma transacción.
 * LCV-HU-02/04: recibe lotes, los lista con su estado y calcula la existencia vigente. LCV-HU-05: consumo FEFO
 * con bloqueo pesimista, salidas manuales y baja de vencidos (D33).
 */
@Service
public class InventoryService {

    public static final String QUANTITY_POSITIVE = "La cantidad debe ser mayor que 0.";
    public static final String PRESENTATIONS_POSITIVE = "Las presentaciones deben ser mayores que 0.";
    public static final String QUANTITY_OR_PRESENTATIONS_REQUIRED =
            "Indica la cantidad o las presentaciones recibidas.";
    public static final String QUANTITY_OR_PRESENTATIONS_BOTH =
            "Indica la cantidad o las presentaciones, no ambas.";
    public static final String NO_PORTIONS_CONFIGURED = "Este producto no tiene porciones por presentación "
            + "configuradas: registra la entrada con la cantidad.";
    public static final String PRESENTATIONS_OVERFLOW = "La cantidad de presentaciones es demasiado grande.";
    public static final String EXPIRES_ON_REQUIRED = "La fecha de vencimiento es obligatoria.";
    public static final String EXPIRES_ON_PAST = "La fecha de vencimiento no puede ser anterior a hoy.";
    public static final String PRODUCT_NOT_FOUND = "El producto no existe.";
    public static final String NOT_TRACKED = "Este producto no controla existencias.";
    /** {@code stock_movement.note} es {@code varchar(140)} (V3). */
    public static final int NOTE_MAX = 140;
    public static final String OUTPUT_TYPE_REQUIRED = "El tipo de salida es obligatorio.";
    public static final String OUTPUT_TYPE_INVALID = "El tipo de salida no existe o está inactivo.";
    public static final String NOTE_REQUIRED = "La observación es obligatoria.";
    public static final String NOTE_TOO_LONG = "La observación admite máximo " + NOTE_MAX + " caracteres.";

    private final StockLotRepository lots;
    private final StockMovementRepository movements;
    private final ProductRepository products;
    private final OutputTypeRepository outputTypes;
    private final Clock clock;
    private final ZoneId businessZone;

    @PersistenceContext
    private EntityManager entityManager;

    public InventoryService(StockLotRepository lots, StockMovementRepository movements, ProductRepository products,
            OutputTypeRepository outputTypes, Clock clock, ZoneId businessZone) {
        this.lots = lots;
        this.movements = movements;
        this.products = products;
        this.outputTypes = outputTypes;
        this.clock = clock;
        this.businessZone = businessZone;
    }

    /** "Hoy" en la zona de negocio según el {@code Clock} (D16). */
    public LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), businessZone);
    }

    /**
     * Recibe un lote: crea el {@code stock_lot} y su movimiento {@code LOT_IN} en la misma transacción. Sin temporada
     * indicada (nula o en blanco), el lote toma la del producto. Cantidad {@code > 0} y vencimiento {@code >= hoy};
     * si no, 400 con {@code errors[]} por campo. Producto inexistente: 404.
     */
    @Transactional
    public LotView receiveLot(long productId, Integer quantity, LocalDate expiresOn, String seasonName, long userId) {
        return receiveLot(productId, quantity, expiresOn, seasonName, null, userId, false);
    }

    /** Entrada pública con motivo obligatorio, vencimiento real y movimiento enlazado en una sola transacción. */
    @Transactional
    public LotView receiveLot(long productId, Integer quantity, LocalDate expiresOn, String seasonName, String reason,
            long userId) {
        return receiveLot(productId, quantity, null, expiresOn, seasonName, reason, userId);
    }

    /**
     * Entrada pública que admite {@code quantity} (porciones, shots o unidades sueltas) o {@code presentations}
     * (P8), exactamente una. Con {@code presentations} el lote y el movimiento registran
     * {@code presentations × portionsPerPresentation}.
     */
    @Transactional
    public LotView receiveLot(long productId, Integer quantity, Integer presentations, LocalDate expiresOn,
            String seasonName, String reason, long userId) {
        return receiveLot(productId, quantity, presentations, expiresOn, seasonName, reason, userId, true);
    }

    private LotView receiveLot(long productId, Integer quantity, LocalDate expiresOn, String seasonName, String reason,
            long userId, boolean requireReason) {
        return receiveLot(productId, quantity, null, expiresOn, seasonName, reason, userId, requireReason);
    }

    private LotView receiveLot(long productId, Integer quantity, Integer presentations, LocalDate expiresOn,
            String seasonName, String reason, long userId, boolean requireReason) {
        List<FieldError> errors = new ArrayList<>();
        if (quantity != null && presentations != null) {
            errors.add(new FieldError("quantity", QUANTITY_OR_PRESENTATIONS_BOTH));
        } else if (quantity == null && presentations == null) {
            errors.add(new FieldError("quantity", QUANTITY_OR_PRESENTATIONS_REQUIRED));
        } else if (quantity != null && quantity <= 0) {
            errors.add(new FieldError("quantity", QUANTITY_POSITIVE));
        } else if (presentations != null && presentations <= 0) {
            errors.add(new FieldError("presentations", PRESENTATIONS_POSITIVE));
        }
        if (expiresOn == null) {
            errors.add(new FieldError("expiresOn", EXPIRES_ON_REQUIRED));
        } else if (expiresOn.isBefore(today())) {
            errors.add(new FieldError("expiresOn", EXPIRES_ON_PAST));
        }
        String note = reason == null ? null : reason.trim();
        if (requireReason && (note == null || note.isEmpty())) {
            errors.add(new FieldError("reason", NOTE_REQUIRED));
        } else if (note != null && note.length() > NOTE_MAX) {
            errors.add(new FieldError("reason", NOTE_TOO_LONG));
        }
        if (!errors.isEmpty()) {
            throw new InvalidFieldsException(errors);
        }
        // Se bloquea primero la fila del producto: la razón por presentación que se lee es la vigente y no cambia
        // mientras dura la entrada (la edición del producto toma el mismo bloqueo).
        Product product = requireTracked(lockProduct(productId));
        int received = quantity != null ? quantity : toPortions(product, presentations);
        StockLot lot = register(product, received, expiresOn, seasonName, userId, clock.instant(), MovementType.LOT_IN,
                note, "INVENTORY");
        return LotView.of(lot, product.getName(), today());
    }

    private static int toPortions(Product product, int presentations) {
        Integer perPresentation = product.getPortionsPerPresentation();
        if (perPresentation == null) {
            throw BusinessException.rule(NO_PORTIONS_CONFIGURED);
        }
        try {
            return Math.multiplyExact(presentations, perPresentation);
        } catch (ArithmeticException e) {
            throw BusinessException.rule(PRESENTATIONS_OVERFLOW);
        }
    }

    /**
     * Bloquea la fila del producto y dice si tiene historial de existencias: cualquier movimiento o algún lote con
     * cantidad (vigente o vencido). Lo usa la edición del producto para proteger la interpretación del stock (P8).
     * Producto inexistente: 404.
     */
    @Transactional
    public StockFootprint lockFootprint(long productId) {
        lockProduct(productId);
        return new StockFootprint(movements.existsByProductId(productId),
                lots.existsByProductIdAndQuantityAvailableGreaterThan(productId, 0));
    }

    /** Historial de existencias de un producto en el momento de consultarlo. */
    public record StockFootprint(boolean hasMovements, boolean hasStockOnHand) {
    }

    /** Lote inicial creado junto al producto; comparte su transacción y distingue el origen en el historial. */
    @Transactional
    public LotView receiveInitialLot(long productId, Integer quantity, LocalDate expiresOn, long userId) {
        if (quantity == null || quantity <= 0) {
            throw new InvalidFieldsException(List.of(new FieldError("initialLot.quantity", QUANTITY_POSITIVE)));
        }
        if (expiresOn == null) {
            throw new InvalidFieldsException(List.of(new FieldError("initialLot.expiresOn", EXPIRES_ON_REQUIRED)));
        }
        if (expiresOn.isBefore(today())) {
            throw new InvalidFieldsException(List.of(new FieldError("initialLot.expiresOn", EXPIRES_ON_PAST)));
        }
        Product product = findProduct(productId);
        StockLot lot = register(product, quantity, expiresOn, null, userId, clock.instant(), MovementType.LOT_IN,
                null, "INITIAL_STOCK");
        return LotView.of(lot, product.getName(), today());
    }

    /** Lotes de un producto con su estado, ordenados por vencimiento y luego por id. Producto inexistente: 404. */
    @Transactional(readOnly = true)
    public List<LotView> lotsOf(long productId) {
        Product product = findProduct(productId);
        LocalDate today = today();
        return lots.findByProductIdOrderByExpiresOnAscIdAsc(productId).stream()
                .map(lot -> LotView.of(lot, product.getName(), today))
                .toList();
    }

    /**
     * Solo para los datos de ejemplo del perfil {@code local}: admite lotes ya vencidos y una fecha de recepción
     * pasada. Igual que {@link #receiveLot}, registra el movimiento {@code LOT_IN}.
     */
    @Transactional
    public StockLot loadSampleLot(long productId, int quantity, LocalDate expiresOn, String seasonName,
            Instant receivedAt, long userId) {
        if (expiresOn == null) {
            throw BusinessException.rule("La fecha de vencimiento es obligatoria.");
        }
        if (quantity <= 0) {
            throw BusinessException.rule(QUANTITY_POSITIVE);
        }
        return register(findProduct(productId), quantity, expiresOn, seasonName, userId, receivedAt,
                MovementType.LOT_IN, null, "INVENTORY");
    }

    /** {@code true} si el producto tiene algún lote (vigente o no). */
    @Transactional(readOnly = true)
    public boolean hasLots(long productId) {
        return lots.existsByProductId(productId);
    }

    /** Existencia vigente de un producto. */
    @Transactional(readOnly = true)
    public int available(long productId) {
        return availableByProduct(List.of(productId)).getOrDefault(productId, 0);
    }

    /** Existencia vigente por producto (los productos sin lotes vigentes no aparecen en el mapa). */
    @Transactional(readOnly = true)
    public Map<Long, Integer> availableByProduct(Collection<Long> productIds) {
        Map<Long, Integer> result = new HashMap<>();
        if (productIds.isEmpty()) {
            return result;
        }
        for (StockLotRepository.ProductAvailability row : lots.sumAvailable(productIds, today())) {
            result.put(row.getProductId(), Math.toIntExact(row.getAvailable()));
        }
        return result;
    }

    /**
     * Consumo FEFO (D33): bloquea con {@code SELECT … FOR UPDATE} los lotes vigentes del producto en orden de
     * vencimiento y descuenta {@code quantity} repartiéndola entre ellos. Registra un movimiento de cantidad negativa
     * por lote tocado (con {@code orderId} si se indica), en la transacción del llamador si la hay. Cantidad {@code > 0}
     * y {@code <=} la existencia vigente; si no, {@link InsufficientStockException} (400 en {@code quantity}) y no
     * cambia nada.
     * <p>
     * Contrato para el llamador:
     * <ul>
     * <li>Si consume varios productos en una misma transacción, debe llamarlo en orden ascendente de
     * {@code productId} (el mismo orden de bloqueo que {@code lockExpired}) para evitar interbloqueos.</li>
     * <li>No debe cargar esas entidades {@code StockLot} antes en la misma transacción: el contexto de persistencia
     * conservaría su estado viejo en lugar del que devuelve el bloqueo y el {@code @Version} fallaría con
     * {@code OptimisticLockException}.</li>
     * </ul>
     *
     * @param type {@code SALE} o {@code MANUAL_OUT}; cualquier otro es un error de programación
     * @return cuánto tomó de cada lote, en orden FEFO
     * @throws IllegalArgumentException si {@code type} no es un tipo de consumo
     */
    @Transactional
    public List<LotAllocation> consume(long productId, Integer quantity, MovementType type, String note, long userId,
            Long orderId) {
        return consume(productId, quantity, type, null, note, userId, orderId);
    }

    /** Igual que el consumo sin tipo de salida; {@code outputTypeId} se guarda en cada movimiento (D58). */
    @Transactional
    public List<LotAllocation> consume(long productId, Integer quantity, MovementType type, Long outputTypeId,
            String note, long userId, Long orderId) {
        if (type != MovementType.SALE && type != MovementType.MANUAL_OUT) {
            throw new IllegalArgumentException("Tipo de movimiento no admitido en un consumo: " + type);
        }
        return consumeLocked(productId, quantity, type, outputTypeId, note, userId, orderId,
                type == MovementType.SALE ? "ORDERS" : "INVENTORY");
    }

    private List<LotAllocation> consumeLocked(long productId, Integer quantity, MovementType type,
            Long outputTypeId, String note, long userId, Long orderId, String origin) {
        if (quantity == null || quantity <= 0) {
            throw new InvalidFieldsException(List.of(new FieldError("quantity", QUANTITY_POSITIVE)));
        }
        requireTracked(lockProduct(productId));
        List<StockLot> available = lots.lockAvailable(productId, today());
        int total = available.stream().mapToInt(StockLot::getQuantityAvailable).sum();
        if (total < quantity) {
            throw new InsufficientStockException(productId, total);
        }
        Instant now = clock.instant();
        List<LotAllocation> allocations = new ArrayList<>();
        int pending = quantity;
        int runningStock = total;
        for (StockLot lot : available) {
            if (pending == 0) {
                break;
            }
            int taken = lot.take(pending);
            pending -= taken;
            allocations.add(new LotAllocation(lot.getId(), lot.getExpiresOn(), taken));
            movements.save(new StockMovement(productId, lot.getId(), type, outputTypeId, -taken, note, orderId,
                    userId, now, runningStock, runningStock - taken, origin));
            runningStock -= taken;
        }
        return allocations;
    }

    /** Ajuste al conteo físico: crea lote para delta positivo o consume por FEFO para delta negativo. */
    @Transactional
    public AdjustmentView adjustCount(Long productId, Integer countedStock, String reason, LocalDate expiresOn,
            long userId) {
        List<FieldError> errors = new ArrayList<>();
        if (productId == null) {
            errors.add(new FieldError("productId", "El producto es obligatorio."));
        }
        if (countedStock == null || countedStock < 0) {
            errors.add(new FieldError("countedStock", "El conteo físico no puede ser negativo."));
        }
        String note = reason == null ? "" : reason.trim();
        if (note.isEmpty()) {
            errors.add(new FieldError("reason", NOTE_REQUIRED));
        } else if (note.length() > NOTE_MAX) {
            errors.add(new FieldError("reason", NOTE_TOO_LONG));
        }
        if (!errors.isEmpty()) {
            throw new InvalidFieldsException(errors);
        }

        Product product = requireTracked(lockProduct(productId));
        int previousStock = available(productId);
        int delta = countedStock - previousStock;
        if (delta > 0) {
            if (expiresOn == null) {
                throw new InvalidFieldsException(List.of(new FieldError("expiresOn", EXPIRES_ON_REQUIRED)));
            }
            if (expiresOn.isBefore(today())) {
                throw new InvalidFieldsException(List.of(new FieldError("expiresOn", EXPIRES_ON_PAST)));
            }
            register(product, delta, expiresOn, null, userId, clock.instant(), MovementType.ADJUSTMENT_IN, note,
                    "INVENTORY");
        } else if (delta < 0) {
            int decrease = Math.negateExact(delta);
            List<StockLot> availableLots = lots.lockAvailable(productId, today());
            int availableStock = availableLots.stream().mapToInt(StockLot::getQuantityAvailable).sum();
            if (decrease > availableStock) {
                throw new InvalidFieldsException(List.of(new FieldError("countedStock",
                        "El ajuste supera la existencia disponible de " + availableStock + " unidades.")));
            }
            consumeLocked(productId, decrease, MovementType.ADJUSTMENT_OUT, null, note, userId, null, "INVENTORY");
        }
        return new AdjustmentView(productId, countedStock, delta, previousStock, countedStock);
    }

    /**
     * Devuelve al stock lo que consumió un pedido cancelado (LCV-HU-11, D39): suma cada cantidad al lote exacto de
     * {@code order_item_lot} (también si ya venció: queda vencida, spec §3.2) y registra un movimiento
     * {@code ORDER_CANCEL_RETURN} positivo por lote, en la transacción del llamador.
     *
     * @param quantityByLot cantidad total a devolver por id de lote
     */
    @Transactional
    public void returnToLots(long orderId, Map<Long, Integer> quantityByLot, long userId) {
        if (quantityByLot.isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        List<Long> productIds = entityManager.createQuery(
                "select distinct lot.productId from StockLot lot where lot.id in :ids order by lot.productId",
                Long.class).setParameter("ids", quantityByLot.keySet()).getResultList();
        productIds.forEach(this::lockProduct);
        List<StockLot> lockedLots = lots.lockByIds(quantityByLot.keySet());
        Map<Long, Integer> runningStock = availableByProduct(lockedLots.stream().map(StockLot::getProductId).distinct()
                .toList());
        for (StockLot lot : lockedLots) {
            int units = quantityByLot.get(lot.getId());
            int previousStock = runningStock.getOrDefault(lot.getProductId(), 0);
            lot.giveBack(units);
            int newStock = previousStock + (lot.getExpiresOn().isBefore(today()) ? 0 : units);
            movements.save(new StockMovement(lot.getProductId(), lot.getId(), MovementType.ORDER_CANCEL_RETURN, null,
                    units, null, orderId, userId, now, previousStock, newStock, "ORDERS"));
            runningStock.put(lot.getProductId(), newStock);
        }
    }

    /**
     * Salida manual (LCV-HU-05 CA2, D58): {@code outputTypeId} de un tipo activo, observación obligatoria (recortada,
     * máximo {@link #NOTE_MAX}) y cantidad {@code > 0} y {@code <=} la vigente; si no, 400 por campo.
     * Producto inexistente: 404; tipo inexistente o inactivo: 422. Consume en FEFO
     * con {@link #consume} y guarda {@code MANUAL_OUT} con el tipo elegido.
     */
    @Transactional
    public OutputView registerOutput(Long productId, Integer quantity, Long outputTypeId, String note, long userId) {
        List<FieldError> errors = new ArrayList<>();
        if (productId == null) {
            errors.add(new FieldError("productId", "El producto es obligatorio."));
        }
        if (quantity == null || quantity <= 0) {
            errors.add(new FieldError("quantity", QUANTITY_POSITIVE));
        }
        if (outputTypeId == null) {
            errors.add(new FieldError("outputTypeId", OUTPUT_TYPE_REQUIRED));
        }
        String trimmedNote = note == null ? "" : note.trim();
        if (trimmedNote.isEmpty()) {
            errors.add(new FieldError("note", NOTE_REQUIRED));
        } else if (trimmedNote.length() > NOTE_MAX) {
            errors.add(new FieldError("note", NOTE_TOO_LONG));
        }
        if (!errors.isEmpty()) {
            throw new InvalidFieldsException(errors);
        }
        Product product = findProduct(productId);
        OutputType outputType = outputTypes.findById(outputTypeId).filter(OutputType::isActive)
                .orElseThrow(() -> BusinessException.rule(OUTPUT_TYPE_INVALID));
        List<LotAllocation> consumed = consume(productId, quantity, MovementType.MANUAL_OUT, outputTypeId,
                trimmedNote, userId, null);
        return new OutputView(productId, product.getName(), MovementType.MANUAL_OUT, outputType.getId(),
                outputType.getName(), quantity, consumed, available(productId));
    }

    /**
     * "Dar de baja vencidos" (LCV-HU-05 CA3): deja en 0 los lotes con {@code expiresOn < hoy} y cantidad, de todos los
     * productos, con un movimiento {@code EXPIRED_WRITE_OFF} de cantidad negativa por lote, en una transacción.
     */
    @Transactional
    public WriteOffView writeOffExpired(long userId) {
        Instant now = clock.instant();
        int lotCount = 0;
        int units = 0;
        for (StockLot lot : lots.lockExpired(today())) {
            int written = lot.writeOff();
            int stock = available(lot.getProductId());
            movements.save(new StockMovement(lot.getProductId(), lot.getId(), MovementType.EXPIRED_WRITE_OFF, null,
                    -written, null, null, userId, now, stock, stock, "INVENTORY"));
            lotCount++;
            units += written;
        }
        return new WriteOffView(lotCount, units);
    }

    /** Mensaje de cantidad mayor que la existencia vigente. */
    public static String notEnough(int available) {
        return "Solo hay " + available + " disponibles.";
    }

    private Product findProduct(long productId) {
        return products.findById(productId).orElseThrow(() -> BusinessException.notFound(PRODUCT_NOT_FOUND));
    }

    private StockLot register(Product product, int quantity, LocalDate expiresOn, String seasonName, long userId,
            Instant receivedAt, MovementType type, String note, String origin) {
        long productId = product.getId();
        requireTracked(lockProduct(productId));
        int previousStock = available(productId);
        String season = seasonName != null && !seasonName.isBlank() ? seasonName.trim() : product.getSeasonName();
        StockLot lot = lots.save(new StockLot(productId, quantity, expiresOn, season, receivedAt, userId));
        int newStock = previousStock + (expiresOn.isBefore(today()) ? 0 : quantity);
        movements.save(new StockMovement(productId, lot.getId(), type, null, quantity, note, null, userId,
                clock.instant(), previousStock, newStock, origin));
        return lot;
    }

    /** Solo los productos que controlan existencias tienen lotes y movimientos (combos: no). */
    private static Product requireTracked(Product product) {
        if (!product.isTracksStock()) {
            throw BusinessException.rule(NOT_TRACKED);
        }
        return product;
    }

    private Product lockProduct(long productId) {
        Product product = entityManager.find(Product.class, productId, LockModeType.PESSIMISTIC_WRITE);
        if (product == null) {
            throw BusinessException.notFound(PRODUCT_NOT_FOUND);
        }
        return product;
    }
}
