package co.lacava.gestion.inventory.application;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.inventory.domain.OutputType;
import co.lacava.gestion.inventory.domain.MovementType;
import co.lacava.gestion.inventory.domain.StockMovement;
import co.lacava.gestion.inventory.infrastructure.OutputTypeRepository;
import co.lacava.gestion.inventory.infrastructure.StockLotRepository;
import co.lacava.gestion.inventory.infrastructure.StockLotRepository.ProductStock;
import co.lacava.gestion.inventory.infrastructure.StockMovementRepository;
import co.lacava.gestion.menu.domain.Product;
import co.lacava.gestion.menu.infrastructure.ProductRepository;
import co.lacava.gestion.shared.api.LikePattern;
import co.lacava.gestion.shared.error.FieldError;
import co.lacava.gestion.shared.error.InvalidFieldsException;
import co.lacava.gestion.users.domain.AppUser;
import co.lacava.gestion.users.infrastructure.AppUserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Tuple;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Order;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

/**
 * Vista de inventario y alertas (LCV-HU-06, D34). Solo lectura: filtra y pagina en la consulta y agrega los lotes
 * de la página con una sola consulta agrupada (sin N+1).
 */
@Service
public class InventoryViewService {

    public static final String SORT_INVALID = "Solo se puede ordenar por: name, available o minStock.";
    public static final String RANGE_INVALID = "La fecha inicial no puede ser posterior a la final.";

    public static final String TYPE_INVALID = "Tipo de movimiento no válido.";

    private static final List<String> SORTABLE = List.of("name", "available", "minStock");

    private final ProductRepository products;
    private final StockLotRepository lots;
    private final StockMovementRepository movements;
    private final AppUserRepository users;
    private final OutputTypeRepository outputTypes;
    private final InventoryService inventory;
    private final ZoneId businessZone;

    @PersistenceContext
    private EntityManager entityManager;

    public InventoryViewService(ProductRepository products, StockLotRepository lots,
            StockMovementRepository movements, AppUserRepository users, OutputTypeRepository outputTypes,
            InventoryService inventory, ZoneId businessZone) {
        this.products = products;
        this.lots = lots;
        this.movements = movements;
        this.users = users;
        this.outputTypes = outputTypes;
        this.inventory = inventory;
        this.businessZone = businessZone;
    }

    /**
     * Productos activos con su existencia (CA2) y filtros por nombre, categoría, estado y temporada (CA3).
     * Orden por defecto: nombre; se admite {@code name}, {@code available} y {@code minStock}; desempate por id.
     */
    @Transactional(readOnly = true)
    public Page<InventoryRow> search(String q, Long categoryId, String state, String season, Pageable pageable) {
        return search(q, categoryId, state, season, pageable, false);
    }

    @Transactional(readOnly = true)
    public Page<InventoryRow> search(String q, Long categoryId, String state, String season, Pageable pageable,
            boolean includeInactive) {
        LocalDate today = inventory.today();
        Specification<Product> spec = includeInactive ? tracked() : active();
        if (state != null && !state.isBlank()) {
            InventoryStateFilter filter = InventoryStateFilter.parse(state).orElseThrow(
                    () -> new InvalidFieldsException(List.of(new FieldError("state", InventoryStateFilter.INVALID))));
            spec = spec.and(filter.toSpecification(today));
        }
        if (q != null && !q.isBlank()) {
            String pattern = LikePattern.contains(q);
            spec = spec.and((root, query, cb) -> cb.like(cb.lower(root.get("name")), pattern, '\\'));
        }
        if (categoryId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("category").get("id"), categoryId));
        }
        if (season != null && !season.isBlank()) {
            String name = season.trim().toLowerCase(Locale.ROOT);
            spec = spec.and((root, query, cb) -> cb.equal(cb.lower(root.get("seasonName")), name));
        }
        spec = spec.and(orderBy(pageable.getSort(), today));
        Page<Product> page = products.findAll(spec,
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()));
        Map<Long, ProductStock> stock = page.isEmpty() ? Map.of()
                : lots.stockByProduct(page.map(Product::getId).getContent(), today).stream()
                        .collect(Collectors.toMap(ProductStock::getProductId, Function.identity()));
        return page.map(p -> row(p, stock.get(p.getId()), today));
    }

    /** Contadores de alertas sobre los productos activos, con las mismas definiciones que los filtros (CA1). */
    @Transactional(readOnly = true)
    public InventorySummary summary() {
        LocalDate today = inventory.today();
        return new InventorySummary(
                products.count(active().and(InventoryStateFilter.OUT.toSpecification(today))),
                products.count(active().and(InventoryStateFilter.LOW.toSpecification(today))),
                products.count(active().and(InventoryStateFilter.EXPIRING.toSpecification(today))),
                lots.sumExpiredOfActiveProducts(today),
                products.findActiveSeasonNames());
    }

    /** Productos activos con lotes vencidos: el mismo conjunto del filtro {@code HAS_EXPIRED} (D34, D48). */
    @Transactional(readOnly = true)
    public long productsWithExpired() {
        return products.count(active().and(InventoryStateFilter.HAS_EXPIRED.toSpecification(inventory.today())));
    }

    /**
     * Movimientos recientes (CA4), del más nuevo al más viejo, con filtro por producto y por fechas
     * {@code from}/{@code to} inclusivas en la zona de negocio. {@code from > to}: 400 en {@code from}.
     */
    @Transactional(readOnly = true)
    public Page<MovementView> movements(Long productId, LocalDate from, LocalDate to, Pageable pageable) {
        return movements(productId, null, null, from, to, pageable);
    }

    @Transactional(readOnly = true)
    public Page<MovementView> movements(Long productId, String q, MovementType type, LocalDate from, LocalDate to,
            Pageable pageable) {
        return movements(productId, q, type == null ? null : type.name(), null, from, to, pageable);
    }

    /**
     * Historial con los mismos filtros que {@link #movementsSummary}. {@code type} es un valor de
     * {@link MovementType} o el virtual {@code ADJUSTMENT} (ADJUSTMENT_IN o ADJUSTMENT_OUT); otro valor: 400 en
     * {@code type}. {@code outputTypeId} filtra por tipo de salida configurable (D58), incluidos los movimientos
     * legados que V9 vinculó a un tipo.
     */
    @Transactional(readOnly = true)
    public Page<MovementView> movements(Long productId, String q, String type, Long outputTypeId, LocalDate from,
            LocalDate to, Pageable pageable) {
        Specification<StockMovement> spec = movementFilter(productId, q, type, outputTypeId, from, to);
        Page<StockMovement> page = movements.findAll(spec, PageRequest.of(pageable.getPageNumber(),
                pageable.getPageSize(), Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))));
        Map<Long, String> productNames = products
                .findAllById(page.map(StockMovement::getProductId).toSet()).stream()
                .collect(Collectors.toMap(Product::getId, Product::getName));
        Map<Long, String> userNames = users.findAllById(page.map(StockMovement::getUserId).toSet()).stream()
                .collect(Collectors.toMap(AppUser::getId, AppUser::getFullName));
        Map<Long, String> outputTypeNames = outputTypes
                .findAllById(page.stream().map(StockMovement::getOutputTypeId).filter(Objects::nonNull).toList())
                .stream().collect(Collectors.toMap(OutputType::getId, OutputType::getName));
        return page.map(m -> new MovementView(m.getId(), m.getCreatedAt(), m.getProductId(),
                productNames.get(m.getProductId()), m.getLotId(), m.getType(),
                m.getOutputTypeId() == null ? null : outputTypeNames.get(m.getOutputTypeId()), m.getQuantity(),
                m.getPreviousStock(), m.getNewStock(), m.getOrigin(), m.getNote(),
                m.getOrderId(), userNames.get(m.getUserId())));
    }

    /**
     * Conteos del historial filtrado (mismos filtros que el listado), calculados en la base y agrupados por tipo:
     * entradas, salidas y ajustes. Un tipo sin clasificar solo suma al total.
     */
    @Transactional(readOnly = true)
    public MovementSummary movementsSummary(Long productId, String q, String type, Long outputTypeId,
            LocalDate from, LocalDate to) {
        Specification<StockMovement> spec = movementFilter(productId, q, type, outputTypeId, from, to);
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Tuple> query = cb.createTupleQuery();
        Root<StockMovement> root = query.from(StockMovement.class);
        Predicate predicate = spec.toPredicate(root, query, cb);
        query.multiselect(root.get("type").alias("type"), cb.count(root).alias("n")).groupBy(root.get("type"));
        if (predicate != null) {
            query.where(predicate);
        }
        long entries = 0;
        long exits = 0;
        long adjustments = 0;
        long total = 0;
        for (Tuple row : entityManager.createQuery(query).getResultList()) {
            MovementType rowType = row.get("type", MovementType.class);
            long n = row.get("n", Long.class);
            total += n;
            switch (rowType) {
                case LOT_IN, ORDER_CANCEL_RETURN -> entries += n;
                case SALE, MANUAL_OUT, WASTE_OUT, DAMAGED_OUT, INTERNAL_USE_OUT, EXPIRED_WRITE_OFF -> exits += n;
                case ADJUSTMENT_IN, ADJUSTMENT_OUT -> adjustments += n;
            }
        }
        return new MovementSummary(entries, exits, adjustments, total);
    }

    private Specification<StockMovement> movementFilter(Long productId, String q, String typeValue,
            Long outputTypeId, LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new InvalidFieldsException(List.of(new FieldError("from", RANGE_INVALID)));
        }
        Specification<StockMovement> spec = (root, query, cb) -> cb.conjunction();
        if (productId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("productId"), productId));
        }
        if (typeValue != null && !typeValue.isBlank()) {
            List<MovementType> types = parseTypes(typeValue.trim());
            spec = spec.and((root, query, cb) -> root.get("type").in(types));
        }
        if (outputTypeId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("outputTypeId"), outputTypeId));
        }
        if (q != null && !q.isBlank()) {
            String pattern = LikePattern.contains(q);
            spec = spec.and((root, query, cb) -> {
                var productIds = query.subquery(Long.class);
                var product = productIds.from(Product.class);
                productIds.select(product.get("id"))
                        .where(cb.like(cb.lower(product.get("name")), pattern, '\\'));
                var userIds = query.subquery(Long.class);
                var user = userIds.from(AppUser.class);
                userIds.select(user.get("id"))
                        .where(cb.like(cb.lower(user.get("fullName")), pattern, '\\'));
                return cb.or(root.get("productId").in(productIds), root.get("userId").in(userIds),
                        cb.like(cb.lower(root.get("note")), pattern, '\\'));
            });
        }
        if (from != null) {
            Instant start = from.atStartOfDay(businessZone).toInstant();
            spec = spec.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("createdAt"), start));
        }
        if (to != null) {
            Instant end = to.plusDays(1).atStartOfDay(businessZone).toInstant();
            spec = spec.and((root, query, cb) -> cb.lessThan(root.get("createdAt"), end));
        }
        return spec;
    }

    private static List<MovementType> parseTypes(String value) {
        if ("ADJUSTMENT".equals(value)) {
            return List.of(MovementType.ADJUSTMENT_IN, MovementType.ADJUSTMENT_OUT);
        }
        try {
            return List.of(MovementType.valueOf(value));
        } catch (IllegalArgumentException e) {
            throw new InvalidFieldsException(List.of(new FieldError("type", TYPE_INVALID)));
        }
    }

    private static InventoryRow row(Product product, ProductStock stock, LocalDate today) {
        int available = stock == null ? 0 : Math.toIntExact(stock.getAvailable());
        int expiredUnits = stock == null ? 0 : Math.toIntExact(stock.getExpiredUnits());
        LocalDate next = stock == null ? null : stock.getNextExpiresOn();
        Integer days = next == null ? null : Math.toIntExact(ChronoUnit.DAYS.between(today, next));
        InventoryState state = InventoryState.of(product.getSeasonUntil(), available, product.getMinStock(), days,
                today);
        Integer perPresentation = product.getPortionsPerPresentation();
        Integer presentations = perPresentation == null ? null : available / perPresentation;
        Integer loose = perPresentation == null ? null : available % perPresentation;
        return new InventoryRow(product.getId(), product.getName(), product.getIcon(), product.getCategory().getId(),
                product.getCategory().getName(), product.getSeasonName(), product.getSeasonUntil(), available,
                product.getMinStock(), next, days, expiredUnits, state, expiredUnits > 0, product.isActive(),
                product.getPortionKind(), perPresentation, presentations, loose);
    }

    /** Inventario solo ve los productos que controlan existencias (los combos se venden sin lotes). */
    private static Specification<Product> tracked() {
        return (root, query, cb) -> cb.isTrue(root.get("tracksStock"));
    }

    private static Specification<Product> active() {
        return tracked().and((root, query, cb) -> cb.isTrue(root.get("active")));
    }

    /**
     * Orden de la consulta dentro de la especificación, porque {@code available} es una subconsulta y no una
     * propiedad. Spring Data descarta el orden en la consulta de conteo.
     */
    private static Specification<Product> orderBy(Sort sort, LocalDate today) {
        for (Sort.Order order : sort) {
            if (!SORTABLE.contains(order.getProperty())) {
                throw new InvalidFieldsException(List.of(new FieldError("sort", SORT_INVALID)));
            }
        }
        return (root, query, cb) -> {
            List<Order> orders = new ArrayList<>();
            for (Sort.Order order : sort) {
                Expression<?> expression = switch (order.getProperty()) {
                    case "available" -> StockSpecifications.available(root, query, cb, today);
                    case "minStock" -> root.get("minStock");
                    default -> root.get("name");
                };
                orders.add(order.isAscending() ? cb.asc(expression) : cb.desc(expression));
            }
            if (orders.isEmpty()) {
                orders.add(cb.asc(root.get("name")));
            }
            orders.add(cb.asc(root.get("id")));
            query.orderBy(orders);
            return cb.conjunction();
        };
    }
}
