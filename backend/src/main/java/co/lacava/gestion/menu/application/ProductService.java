package co.lacava.gestion.menu.application;

import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.inventory.application.InventoryService;
import co.lacava.gestion.menu.domain.Category;
import co.lacava.gestion.menu.domain.ComboCategory;
import co.lacava.gestion.menu.domain.Product;
import co.lacava.gestion.menu.infrastructure.ProductRepository;
import co.lacava.gestion.menu.infrastructure.RecipeLineRepository;
import co.lacava.gestion.shared.api.LikePattern;
import co.lacava.gestion.shared.error.BusinessException;
import co.lacava.gestion.shared.error.FieldError;
import co.lacava.gestion.shared.error.InvalidFieldsException;

/** Productos de la carta (LCV-HU-02). */
@Service
public class ProductService {

    public static final String DUPLICATE_NAME = "Ya existe un producto con ese nombre.";
    public static final String NOT_FOUND = "El producto no existe.";
    public static final String SEASON_UNTIL_REQUIRED = "Indica la fecha \"disponible hasta\" de la temporada.";
    public static final String EXPIRES_ON_REQUIRED = "La fecha de vencimiento es obligatoria.";
    public static final String INVALID_STATE =
            "El estado debe ser ON_MENU, OUT_OF_STOCK, SEASONAL, OUT_OF_SEASON o INACTIVE.";
    public static final String EXPIRES_ON_PAST = "La fecha de vencimiento no puede ser anterior a hoy.";
    public static final String NO_STOCK_INITIAL_LOT =
            "Un producto que no controla existencias no admite lote inicial.";
    public static final String INGREDIENT_IN_RECIPE = "Este producto es insumo de una receta: quítalo de las recetas "
            + "antes de desactivar el control de existencias.";
    public static final String PURCHASE_COST_INVALID = "El costo de compra debe ser mayor que 0.";
    public static final String PORTION = "PORTION";
    public static final String SHOT = "SHOT";
    public static final String PORTION_UNIT = "Porción";
    public static final String SHOT_UNIT = "Shot";
    public static final String PORTION_KIND_INVALID = "El tipo debe ser PORTION (porción) o SHOT (shot).";
    public static final String PORTIONS_INVALID = "Las porciones por presentación deben ser un entero mayor que 0.";
    public static final String PORTIONS_BOTH_OR_NONE =
            "Indica el tipo (porción o shot) y las porciones por presentación, o ninguno de los dos.";
    public static final String PORTIONS_NEED_STOCK =
            "Las porciones y los shots solo aplican a productos que controlan existencias.";
    public static final String PORTIONS_CONVERT_BLOCKED = "Este producto ya tiene existencias, movimientos o recetas "
            + "asociadas: no se puede convertir directamente a porciones o shots. Crea un producto nuevo o deja el "
            + "actual sin existencias, movimientos ni recetas.";
    public static final String PORTIONS_CHANGE_BLOCKED = "Este producto ya tiene existencias o movimientos: no se "
            + "puede cambiar ni quitar el tipo (porción o shot) ni las porciones por presentación.";

    public static final String REQUIRES_RECIPE_TRACKS_STOCK = "La marca «requiere receta» solo aplica a productos "
            + "sin control de existencias: quita el control de existencias o la marca.";
    public static final String REQUIRES_RECIPE_COMBO = "Un combo no puede marcarse como «requiere receta»: se vende "
            + "por sus componentes.";

    /** Campos por los que se puede ordenar el listado; se desempata siempre por id. */
    private static final Set<String> SORTABLE = Set.of("name", "price", "minStock", "createdAt");

    private final ProductRepository products;
    private final RecipeLineRepository recipeLines;
    private final ComboService combos;
    private final CategoryService categories;
    private final InventoryService inventory;
    private final Clock clock;

    public ProductService(ProductRepository products, CategoryService categories, InventoryService inventory,
            Clock clock, RecipeLineRepository recipeLines, ComboService combos) {
        this.combos = combos;
        this.products = products;
        this.recipeLines = recipeLines;
        this.categories = categories;
        this.inventory = inventory;
        this.clock = clock;
    }

    /**
     * Listado paginado con filtros por nombre o proveedor (contiene, sin distinguir mayúsculas), categoría y estado
     * ({@link ProductStateFilter}); todos se aplican en la consulta.
     */
    @Transactional(readOnly = true)
    public Page<ProductView> search(String q, Long categoryId, String state, Boolean sellable,
            Pageable pageable) {
        return search(q, categoryId, state, sellable, null, pageable);
    }

    /** Igual que el listado base; {@code tracksStock} filtra por control de existencias (ausente: todos). */
    @Transactional(readOnly = true)
    public Page<ProductView> search(String q, Long categoryId, String state, Boolean sellable, Boolean tracksStock,
            Pageable pageable) {
        LocalDate today = inventory.today();
        Specification<Product> spec = (root, query, cb) -> cb.conjunction();
        if (state != null && !state.isBlank()) {
            ProductStateFilter filter = ProductStateFilter.parse(state).orElseThrow(
                    () -> new InvalidFieldsException(List.of(new FieldError("state", INVALID_STATE))));
            spec = spec.and(filter.toSpecification(today));
        }
        if (q != null && !q.isBlank()) {
            String pattern = LikePattern.contains(q);
            spec = spec.and((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("name")), pattern, '\\'),
                    cb.like(cb.lower(root.get("supplier")), pattern, '\\')));
        }
        if (sellable != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("sellable"), sellable));
        }
        if (tracksStock != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("tracksStock"), tracksStock));
        }
        if (categoryId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("category").get("id"), categoryId));
        }
        Page<Product> page = products.findAll(spec, withSafeSort(pageable));
        Map<Long, Integer> available = inventory.availableByProduct(page.map(Product::getId).getContent());
        Set<Long> configured = combos.configuredAmong(page.map(Product::getId).getContent());
        return page.map(p -> ProductView.of(p, available.getOrDefault(p.getId(), 0), today,
                configured.contains(p.getId())));
    }

    @Transactional(readOnly = true)
    public ProductView get(long id) {
        return view(find(id));
    }

    @Transactional(readOnly = true)
    public Optional<ProductView> findByName(String name) {
        return products.findByNameIgnoreCase(name.trim()).map(this::view);
    }

    /** Si existe al menos un producto (activo o retirado). */
    @Transactional(readOnly = true)
    public boolean hasProducts() {
        return products.count() > 0;
    }

    /**
     * Crea un producto y, si se indica cantidad, su lote inicial con el movimiento {@code LOT_IN}, todo en una
     * transacción: si el lote falla, el producto no queda creado.
     */
    @Transactional
    public ProductView create(ProductData data, InitialLot initialLot, long userId) {
        List<FieldError> errors = validate(data);
        boolean withLot = initialLot != null && initialLot.quantity() != null;
        if (withLot) {
            if (Boolean.FALSE.equals(data.tracksStock())) {
                errors.add(new FieldError("initialLot", NO_STOCK_INITIAL_LOT));
            }
            if (initialLot.expiresOn() == null) {
                errors.add(new FieldError("initialLot.expiresOn", EXPIRES_ON_REQUIRED));
            } else if (initialLot.expiresOn().isBefore(inventory.today())) {
                errors.add(new FieldError("initialLot.expiresOn", EXPIRES_ON_PAST));
            }
        }
        if (!errors.isEmpty()) {
            throw new InvalidFieldsException(errors);
        }
        String name = data.name().trim();
        if (products.existsByNameIgnoreCase(name)) {
            throw BusinessException.conflict(DUPLICATE_NAME);
        }
        requirePortionsAllowed(data, data.tracksStock() == null || data.tracksStock());
        Product product = new Product(clock.instant());
        apply(product, data, false);
        requireRecipeMarkAllowed(product, false);
        product = products.save(product);
        if (withLot) {
            inventory.receiveInitialLot(product.getId(), initialLot.quantity(), initialLot.expiresOn(), userId);
        }
        return view(product);
    }

    @Transactional
    public ProductView update(long id, ProductData data) {
        // Bloquea la fila del producto antes de leerla: el chequeo de historial y el cambio de porciones (P8) ven
        // el mismo estado que las entradas y ventas concurrentes, que toman el mismo bloqueo.
        // Orden de bloqueo global: categoría destino primero, producto después. Siempre (sin mirar si cambia): un
        // rename concurrente de esa categoría a «Combos» espera aquí y el chequeo de miembro ve el nombre vigente.
        // Si no existe se ignora: requireForAssignment responde igual que antes.
        if (data.categoryId() != null) {
            categories.lockForUpdate(data.categoryId());
        }
        InventoryService.StockFootprint footprint = inventory.lockFootprint(id);
        Product product = find(id);
        List<FieldError> errors = validate(data);
        if (!errors.isEmpty()) {
            throw new InvalidFieldsException(errors);
        }
        if (products.existsByNameIgnoreCaseAndIdNot(data.name().trim(), id)) {
            throw BusinessException.conflict(DUPLICATE_NAME);
        }
        boolean tracksStock = data.tracksStock() == null ? product.isTracksStock() : data.tracksStock();
        requirePortionsAllowed(data, tracksStock);
        guardPortionChange(product, data, footprint);
        boolean wasSellable = product.isSellable();
        boolean sameCategory = product.getCategory() != null
                && product.getCategory().getId().equals(data.categoryId());
        apply(product, data, true);
        // Solo bloquea el CAMBIO a Combos: un miembro que ya estaba en Combos (dato histórico) sigue editable.
        if (!sameCategory && ComboCategory.isCombo(product) && combos.isMember(id)) {
            throw BusinessException.rule(ComboService.MEMBER_CANNOT_BE_COMBO);
        }
        requireRecipeMarkAllowed(product, true);
        if (product.isTracksStock() && recipeLines.existsByProductId(id)) {
            throw BusinessException.rule(RecipeService.TRACKS_STOCK_WITH_RECIPE);
        }
        if (wasSellable && !product.isSellable()) {
            if (combos.hasComposition(id)) {
                throw BusinessException.rule(ComboService.NOT_SELLABLE_COMBO);
            }
            if (combos.isMember(id)) {
                throw BusinessException.rule(ComboService.NOT_SELLABLE_MEMBER);
            }
        }
        if (product.isTracksStock() && combos.hasComposition(id)) {
            throw BusinessException.rule(ComboService.TRACKS_STOCK_WITH_COMBO);
        }
        if (!product.isTracksStock() && recipeLines.existsByIngredientId(id)) {
            throw BusinessException.rule(INGREDIENT_IN_RECIPE);
        }
        return view(product);
    }

    /** Retira el producto de la carta o lo vuelve a poner (CA3). */
    @Transactional
    public ProductView setActive(long id, boolean active) {
        Product product = find(id);
        product.setActive(active, clock.instant());
        return view(product);
    }

    private Product find(long id) {
        return products.findById(id).orElseThrow(() -> BusinessException.notFound(NOT_FOUND));
    }

    private ProductView view(Product product) {
        return ProductView.of(product, inventory.available(product.getId()), inventory.today(),
                combos.hasComposition(product.getId()));
    }

    /** Reglas entre campos que Bean Validation no expresa (CA2). */
    private static List<FieldError> validate(ProductData data) {
        List<FieldError> errors = new ArrayList<>();
        if (trimToNull(data.seasonName()) != null && data.seasonUntil() == null) {
            errors.add(new FieldError("seasonUntil", SEASON_UNTIL_REQUIRED));
        }
        if (data.purchaseCost() != null && data.purchaseCost().signum() <= 0) {
            errors.add(new FieldError("purchaseCost", PURCHASE_COST_INVALID));
        }
        String kind = portionKind(data);
        if (kind != null && !PORTION.equals(kind) && !SHOT.equals(kind)) {
            errors.add(new FieldError("portionKind", PORTION_KIND_INVALID));
        }
        if (data.portionsPerPresentation() != null && data.portionsPerPresentation() <= 0) {
            errors.add(new FieldError("portionsPerPresentation", PORTIONS_INVALID));
        }
        if ((kind == null) != (data.portionsPerPresentation() == null)) {
            errors.add(new FieldError(kind == null ? "portionKind" : "portionsPerPresentation", PORTIONS_BOTH_OR_NONE));
        }
        return errors;
    }

    /** Porciones y shots solo existen en productos que controlan existencias (422). */
    private static void requirePortionsAllowed(ProductData data, boolean tracksStock) {
        if (portionKind(data) != null && !tracksStock) {
            throw BusinessException.rule(PORTIONS_NEED_STOCK);
        }
    }

    /**
     * Protege la interpretación del stock (P8): convertir a porciones/shots un producto con stock, movimientos o
     * recetas, o cambiar/quitar el tipo o la razón de uno que ya tiene historial, es 422. Reenviar los mismos valores
     * no es un cambio.
     */
    private void guardPortionChange(Product product, ProductData data, InventoryService.StockFootprint footprint) {
        String oldKind = product.getPortionKind();
        Integer oldPerPresentation = product.getPortionsPerPresentation();
        boolean unchanged = Objects.equals(oldKind, portionKind(data))
                && Objects.equals(oldPerPresentation, data.portionsPerPresentation());
        if (unchanged) {
            return;
        }
        if (oldKind == null) {
            long id = product.getId();
            if (footprint.hasStockOnHand() || footprint.hasMovements() || recipeLines.existsByProductId(id)
                    || recipeLines.existsByIngredientId(id)) {
                throw BusinessException.rule(PORTIONS_CONVERT_BLOCKED);
            }
        } else if (footprint.hasStockOnHand() || footprint.hasMovements()) {
            throw BusinessException.rule(PORTIONS_CHANGE_BLOCKED);
        }
    }

    /** D83: la marca «requiere receta» solo en productos sin control de existencias y que no sean combos (422). */
    private void requireRecipeMarkAllowed(Product product, boolean existing) {
        if (!product.isRequiresRecipe()) {
            return;
        }
        if (product.isTracksStock()) {
            throw BusinessException.rule(REQUIRES_RECIPE_TRACKS_STOCK);
        }
        if (ComboCategory.isCombo(product) || existing && combos.hasComposition(product.getId())) {
            throw BusinessException.rule(REQUIRES_RECIPE_COMBO);
        }
    }

    private static String portionKind(ProductData data) {
        String kind = trimToNull(data.portionKind());
        return kind == null ? null : kind.toUpperCase(Locale.ROOT);
    }

    private void apply(Product product, ProductData data, boolean existing) {
        boolean sameCategory = product.getCategory() != null
                && product.getCategory().getId().equals(data.categoryId());
        Category category = categories.requireForAssignment(data.categoryId(), existing && sameCategory);
        String seasonName = trimToNull(data.seasonName());
        String controlUnit = trimToNull(data.controlUnit());
        String presentation = data.purchasePresentation() == null && existing ? product.getPurchasePresentation()
                : trimToNull(data.purchasePresentation());
        var purchaseCost = data.purchaseCost() == null && existing ? product.getPurchaseCost()
                : data.purchaseCost() == null ? null
                        : data.purchaseCost().setScale(2, RoundingMode.UNNECESSARY);
        String supplier = data.supplier() == null && existing ? product.getSupplier() : trimToNull(data.supplier());
        // S17: on update a missing minStock keeps the stored value (the Menu form does not send it); on create, 0 = no minimum.
        boolean tracksStock = data.tracksStock() == null ? !existing || product.isTracksStock() : data.tracksStock();
        int minStock = data.minStock() != null ? data.minStock() : existing ? product.getMinStock() : 0;
        boolean sellable = data.sellable() == null ? !existing || product.isSellable() : data.sellable();
        boolean requiresRecipe = data.requiresRecipe() == null ? existing && product.isRequiresRecipe()
                : data.requiresRecipe();
        String kind = portionKind(data);
        if (kind != null) {
            controlUnit = PORTION.equals(kind) ? PORTION_UNIT : SHOT_UNIT;
        } else if (controlUnit == null && existing && isPortionUnit(product.getControlUnit())) {
            controlUnit = "UNIDAD"; // se quitaron las porciones: la unidad ya no es «Porción» ni «Shot»
        }
        product.update(data.name().trim(), category, data.price().setScale(2, RoundingMode.UNNECESSARY),
                trimToNull(data.description()), trimToNull(data.icon()), minStock,
                controlUnit == null ? existing ? product.getControlUnit() : "UNIDAD" : controlUnit, presentation,
                purchaseCost, supplier, seasonName, seasonName == null ? null : data.seasonUntil(), sellable, tracksStock,
                kind, kind == null ? null : data.portionsPerPresentation(), requiresRecipe, clock.instant());
    }

    private static Pageable withSafeSort(Pageable pageable) {
        List<Sort.Order> orders = new ArrayList<>();
        for (Sort.Order order : pageable.getSort()) {
            if (!SORTABLE.contains(order.getProperty())) {
                throw new InvalidFieldsException(List.of(new FieldError("sort",
                        "Solo se puede ordenar por: name, price, minStock o createdAt.")));
            }
            orders.add(order);
        }
        if (orders.isEmpty()) {
            orders.add(Sort.Order.asc("name"));
        }
        orders.add(Sort.Order.asc("id"));
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(orders));
    }

    private static boolean isPortionUnit(String unit) {
        return PORTION_UNIT.equals(unit) || SHOT_UNIT.equals(unit);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
