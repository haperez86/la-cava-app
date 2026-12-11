package co.lacava.gestion.menu.application;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.inventory.application.InventoryService;
import co.lacava.gestion.menu.domain.ComboComponent;
import co.lacava.gestion.menu.domain.ComboOption;
import co.lacava.gestion.menu.domain.ComboOptionGroup;
import co.lacava.gestion.menu.domain.Product;
import co.lacava.gestion.menu.infrastructure.ComboComponentRepository;
import co.lacava.gestion.menu.infrastructure.ComboOptionGroupRepository;
import co.lacava.gestion.menu.infrastructure.ComboOptionRepository;
import co.lacava.gestion.menu.infrastructure.ProductRepository;
import co.lacava.gestion.menu.infrastructure.RecipeLineRepository;
import co.lacava.gestion.shared.error.BusinessException;

/**
 * Composición de los combos (P7, Fase 2 Ola 1): componentes fijos y grupos de opciones configurados por combo.
 * Solo configuración; la selección en el pedido y el descuento de existencias son de la Ola 2. Un combo es un
 * producto sin control de existencias, sin receta propia y de profundidad máxima 2 (sus componentes no son combos).
 */
@Service
public class ComboService {

    public static final int QUANTITY_MAX = RecipeService.LINE_QUANTITY_MAX;
    public static final int GROUP_NAME_MAX = 60;
    public static final String PRODUCT_NOT_FOUND = "El producto no existe.";
    public static final String COMPONENT_NOT_FOUND = "El producto del combo no existe.";
    public static final String COMBO_TRACKS_STOCK = "Un producto que controla existencias no puede ser un combo: "
            + "desactiva primero el control de existencias.";
    public static final String COMBO_HAS_RECIPE = "Un producto con receta no puede ser un combo: quita primero la receta.";
    public static final String COMBO_IS_COMPONENT = "Este producto es componente u opción de otro combo: "
            + "quítalo de esos combos antes de convertirlo en combo.";
    public static final String RECIPE_WITH_COMBO = "Un combo con componentes u opciones no admite receta: "
            + "quita primero la composición del combo.";
    public static final String TRACKS_STOCK_WITH_COMBO = "Un combo con componentes u opciones no puede controlar "
            + "existencias: quita primero la composición.";
    public static final String NOT_SELLABLE_COMBO = "Un combo con componentes u opciones debe seguir siendo "
            + "vendible: quita primero la composición.";
    public static final String NOT_SELLABLE_MEMBER = "Este producto es componente u opción de un combo: "
            + "quítalo de esos combos antes de dejar de venderlo.";
    public static final String MEMBER_CANNOT_BE_COMBO = "Este producto es componente u opción de un combo: "
            + "no puede pasar a la categoría de combos mientras tenga ese uso.";
    public static final String SELF_COMPONENT = "Un combo no puede incluirse a sí mismo.";
    public static final String QUANTITY_POSITIVE = "La cantidad del componente debe ser un entero mayor que 0.";
    public static final String QUANTITY_TOO_LARGE = "La cantidad del componente es demasiado grande (máximo "
            + QUANTITY_MAX + ").";
    public static final String GROUP_NAME_REQUIRED = "El nombre del grupo de opciones es obligatorio.";
    public static final String GROUP_NAME_TOO_LONG = "El nombre del grupo de opciones admite máximo "
            + GROUP_NAME_MAX + " caracteres.";
    public static final String GROUP_WITHOUT_OPTIONS = "Cada grupo de opciones debe tener al menos una opción.";

    private final ComboComponentRepository components;
    private final ComboOptionGroupRepository groups;
    private final ComboOptionRepository options;
    private final ProductRepository products;
    private final RecipeLineRepository recipeLines;
    private final InventoryService inventory;

    public ComboService(ComboComponentRepository components, ComboOptionGroupRepository groups,
            ComboOptionRepository options, ProductRepository products, RecipeLineRepository recipeLines,
            InventoryService inventory) {
        this.inventory = inventory;
        this.components = components;
        this.groups = groups;
        this.options = options;
        this.products = products;
        this.recipeLines = recipeLines;
    }

    /** Componente fijo pedido en un PUT. */
    public record ComponentData(Long productId, Integer quantity) {
    }

    /** Opción pedida en un PUT; {@code active} ausente = activa. */
    public record OptionData(Long productId, Boolean active) {
    }

    /** Grupo pedido en un PUT. */
    public record GroupData(String name, List<OptionData> options) {
    }

    public record ComponentView(Long productId, String productName, int quantity) {
    }

    public record OptionView(Long productId, String productName, boolean active) {
    }

    public record GroupView(Long id, String name, List<OptionView> options) {
    }

    public record ComboView(List<ComponentView> components, List<GroupView> groups) {
    }

    @Transactional(readOnly = true)
    public ComboView get(long comboId) {
        requireProduct(comboId);
        List<ComboComponent> fixed = components.findByComboIdOrderBySortOrderAscIdAsc(comboId);
        List<ComboOptionGroup> groupList = groups.findByComboIdOrderBySortOrderAscIdAsc(comboId);
        Map<Long, List<ComboOption>> optionsByGroup = groupList.isEmpty() ? Map.of()
                : options.findByGroupIdInOrderBySortOrderAscIdAsc(groupList.stream().map(ComboOptionGroup::getId).toList())
                        .stream().collect(Collectors.groupingBy(ComboOption::getGroupId));
        List<Long> ids = new ArrayList<>(fixed.stream().map(ComboComponent::getComponentId).toList());
        optionsByGroup.values().forEach(l -> l.forEach(o -> ids.add(o.getProductId())));
        Map<Long, Product> byId = byId(ids);
        List<ComponentView> componentViews = fixed.stream()
                .map(c -> new ComponentView(c.getComponentId(), byId.get(c.getComponentId()).getName(), c.getQuantity()))
                .toList();
        List<GroupView> groupViews = groupList.stream().map(g -> new GroupView(g.getId(), g.getName(),
                optionsByGroup.getOrDefault(g.getId(), List.of()).stream()
                        .map(o -> new OptionView(o.getProductId(), byId.get(o.getProductId()).getName(), o.isActive()))
                        .toList()))
                .toList();
        return new ComboView(componentViews, groupViews);
    }

    /** Reemplaza toda la composición; listas vacías la quitan. Cualquier regla violada → 422 y no cambia nada. */
    @Transactional
    public ComboView replace(long comboId, List<ComponentData> componentData, List<GroupData> groupData) {
        lockProducts(comboId, componentData, groupData);
        Product combo = requireProduct(comboId);
        boolean empty = componentData.isEmpty() && groupData.isEmpty();
        if (!empty) {
            validate(combo, componentData, groupData);
        }
        groups.deleteOptionsByComboId(comboId);
        groups.deleteByComboId(comboId);
        components.deleteByComboId(comboId);
        int order = 0;
        for (ComponentData c : componentData) {
            components.save(new ComboComponent(comboId, c.productId(), c.quantity(), order++));
        }
        order = 0;
        for (GroupData g : groupData) {
            ComboOptionGroup group = groups.save(new ComboOptionGroup(comboId, g.name().trim(), order++));
            int optionOrder = 0;
            for (OptionData o : g.options()) {
                options.save(new ComboOption(group.getId(), o.productId(), o.active() == null || o.active(),
                        optionOrder++));
            }
        }
        return get(comboId);
    }

    /** Si el producto tiene componentes fijos o grupos de opciones (es un combo configurado). */
    @Transactional(readOnly = true)
    public boolean hasComposition(long productId) {
        return components.existsByComboId(productId) || groups.existsByComboId(productId);
    }

    /** Ids, entre los dados, de los productos con composición; una consulta por tabla (sin N+1). */
    @Transactional(readOnly = true)
    public Set<Long> configuredAmong(Collection<Long> productIds) {
        Set<Long> result = new HashSet<>();
        if (productIds.isEmpty()) {
            return result;
        }
        result.addAll(components.findComboIdsIn(productIds));
        result.addAll(groups.findComboIdsIn(productIds));
        return result;
    }

    /** Si el producto es componente fijo u opción de algún combo. */
    @Transactional(readOnly = true)
    public boolean isMember(long productId) {
        return components.existsByComponentId(productId) || options.existsByProductId(productId);
    }

    /**
     * Guarda de la receta: un combo con composición no admite receta (422). Bloquea la fila del producto antes de
     * mirar la composición, así una edición de composición simultánea espera y la regla se evalúa sobre lo confirmado;
     * debe llamarse dentro de la transacción que guarda la receta.
     */
    @Transactional
    public void assertNoComposition(long productId) {
        products.lockAllByIdOrderById(List.of(productId));
        if (hasComposition(productId)) {
            throw BusinessException.rule(RECIPE_WITH_COMBO);
        }
    }

    /** Componente fijo para resolver un pedido. */
    public record ComponentRef(Long productId, int quantity) {
    }

    /** Grupo de opciones para resolver un pedido: solo los ids de las opciones activas, en el orden configurado. */
    public record GroupRef(Long id, String name, List<Long> activeOptionIds) {
    }

    /** Composición de un combo vista por el pedido. */
    public record Composition(List<ComponentRef> components, List<GroupRef> groups) {
    }

    /** Opción de un grupo para tomar el pedido; {@code orderable} = se puede pedir hoy. */
    public record OrderOptionView(Long productId, String name, boolean orderable) {
    }

    public record OrderGroupView(Long id, String name, List<OrderOptionView> options) {
    }

    public record OrderOptionsView(Long productId, String name, List<ComponentView> components,
            List<OrderGroupView> groups) {
    }

    /**
     * Composición de los productos dados (solo los que la tienen), con una consulta por tabla; para resolver las
     * selecciones y el descuento de un pedido. Sin bloqueos.
     */
    @Transactional(readOnly = true)
    public Map<Long, Composition> compositionsOf(Collection<Long> productIds) {
        Map<Long, Composition> result = new java.util.HashMap<>();
        if (productIds.isEmpty()) {
            return result;
        }
        Map<Long, List<ComboComponent>> fixed = components.findByComboIdInOrderBySortOrderAscIdAsc(productIds).stream()
                .collect(Collectors.groupingBy(ComboComponent::getComboId));
        Map<Long, List<ComboOptionGroup>> groupsByCombo = groups.findByComboIdInOrderBySortOrderAscIdAsc(productIds)
                .stream().collect(Collectors.groupingBy(ComboOptionGroup::getComboId));
        List<Long> groupIds = groupsByCombo.values().stream().flatMap(List::stream).map(ComboOptionGroup::getId)
                .toList();
        Map<Long, List<ComboOption>> optionsByGroup = groupIds.isEmpty() ? Map.of()
                : options.findByGroupIdInOrderBySortOrderAscIdAsc(groupIds).stream()
                        .collect(Collectors.groupingBy(ComboOption::getGroupId));
        Set<Long> comboIds = new HashSet<>(fixed.keySet());
        comboIds.addAll(groupsByCombo.keySet());
        for (Long comboId : comboIds) {
            List<ComponentRef> componentRefs = fixed.getOrDefault(comboId, List.of()).stream()
                    .map(c -> new ComponentRef(c.getComponentId(), c.getQuantity())).toList();
            List<GroupRef> groupRefs = groupsByCombo.getOrDefault(comboId, List.of()).stream()
                    .map(g -> new GroupRef(g.getId(), g.getName(), optionsByGroup.getOrDefault(g.getId(), List.of())
                            .stream().filter(ComboOption::isActive).map(ComboOption::getProductId).toList()))
                    .toList();
            result.put(comboId, new Composition(componentRefs, groupRefs));
        }
        return result;
    }

    /**
     * Lo que necesita la toma de pedido: componentes fijos y, por grupo, solo las opciones activas con
     * {@code orderable} (la misma noción de «se puede pedir» del listado de productos: vendible, activo, en temporada
     * y con existencia si controla stock). Producto sin composición: listas vacías; inexistente: 404.
     */
    @Transactional(readOnly = true)
    public OrderOptionsView orderOptions(long comboId) {
        Product combo = requireProduct(comboId);
        Composition composition = compositionsOf(List.of(comboId)).get(comboId);
        if (composition == null) {
            return new OrderOptionsView(comboId, combo.getName(), List.of(), List.of());
        }
        List<Long> ids = new ArrayList<>(composition.components().stream().map(ComponentRef::productId).toList());
        composition.groups().forEach(g -> ids.addAll(g.activeOptionIds()));
        Map<Long, Product> byId = byId(ids);
        Map<Long, Integer> available = inventory.availableByProduct(ids);
        java.time.LocalDate today = inventory.today();
        // D83: una opción marcada «requiere receta» y sin líneas de receta no se puede pedir.
        Set<Long> withRecipe = new HashSet<>();
        recipeLines.findByProductIdInOrderByIdAsc(ids).forEach(l -> withRecipe.add(l.getProductId()));
        List<ComponentView> componentViews = composition.components().stream()
                .map(c -> new ComponentView(c.productId(), byId.get(c.productId()).getName(), c.quantity())).toList();
        List<OrderGroupView> groupViews = composition.groups().stream()
                .map(g -> new OrderGroupView(g.id(), g.name(), g.activeOptionIds().stream().map(id -> {
                    Product p = byId.get(id);
                    ProductState state = p.isSellable()
                            ? ProductState.of(p.isActive(), p.getSeasonUntil(), today,
                                    p.isTracksStock() ? available.getOrDefault(id, 0) : 1)
                            : ProductState.NOT_SOLD;
                    return new OrderOptionView(id, p.getName(),
                            state.orderable() && !(p.isRequiresRecipe() && !withRecipe.contains(id)));
                }).toList())).toList();
        return new OrderOptionsView(comboId, combo.getName(), componentViews, groupViews);
    }

    private static void addIfPresent(Set<Long> ids, Long id) {
        if (id != null) {
            ids.add(id);
        }
    }

    /** Bloquea el combo y los productos que se le asignan, en orden ascendente de id (D76). */
    private void lockProducts(long comboId, List<ComponentData> componentData, List<GroupData> groupData) {
        Set<Long> ids = new java.util.TreeSet<>();
        ids.add(comboId);
        componentData.forEach(c -> addIfPresent(ids, c.productId()));
        groupData.forEach(g -> g.options().forEach(o -> addIfPresent(ids, o.productId())));
        products.lockAllByIdOrderById(ids);
    }

    private void validate(Product combo, List<ComponentData> componentData, List<GroupData> groupData) {
        if (combo.isTracksStock()) {
            throw BusinessException.rule(COMBO_TRACKS_STOCK);
        }
        if (recipeLines.existsByProductId(combo.getId())) {
            throw BusinessException.rule(COMBO_HAS_RECIPE);
        }
        if (components.existsByComponentId(combo.getId()) || options.existsByProductId(combo.getId())) {
            throw BusinessException.rule(COMBO_IS_COMPONENT);
        }
        List<Long> ids = new ArrayList<>(componentData.stream().map(ComponentData::productId).toList());
        groupData.forEach(g -> g.options().forEach(o -> ids.add(o.productId())));
        Map<Long, Product> byId = byId(ids);

        Set<Long> seen = new HashSet<>();
        for (ComponentData c : componentData) {
            Product p = requireMember(combo, byId.get(c.productId()));
            if (c.quantity() == null || c.quantity() <= 0) {
                throw BusinessException.rule(QUANTITY_POSITIVE);
            }
            if (c.quantity() > QUANTITY_MAX) {
                throw BusinessException.rule(QUANTITY_TOO_LARGE);
            }
            if (!seen.add(p.getId())) {
                throw BusinessException.rule("«" + p.getName() + "» está repetido entre los componentes del combo.");
            }
        }
        Set<String> names = new HashSet<>();
        for (GroupData g : groupData) {
            String name = g.name() == null ? "" : g.name().trim();
            if (name.isEmpty()) {
                throw BusinessException.rule(GROUP_NAME_REQUIRED);
            }
            if (name.length() > GROUP_NAME_MAX) {
                throw BusinessException.rule(GROUP_NAME_TOO_LONG);
            }
            if (!names.add(name.toLowerCase(Locale.ROOT))) {
                throw BusinessException.rule("El grupo «" + name + "» está repetido en el combo.");
            }
            if (g.options().isEmpty()) {
                throw BusinessException.rule(GROUP_WITHOUT_OPTIONS);
            }
            Set<Long> inGroup = new HashSet<>();
            for (OptionData o : g.options()) {
                Product p = requireMember(combo, byId.get(o.productId()));
                if (!inGroup.add(p.getId())) {
                    throw BusinessException.rule("«" + p.getName() + "» está repetido en el grupo «" + name + "».");
                }
            }
        }
    }

    /** Valida un producto como componente u opción: existente, vendible, distinto del combo y sin composición. */
    private Product requireMember(Product combo, Product member) {
        if (member == null) {
            throw BusinessException.rule(COMPONENT_NOT_FOUND);
        }
        if (member.getId().equals(combo.getId())) {
            throw BusinessException.rule(SELF_COMPONENT);
        }
        if (!member.isSellable()) {
            throw BusinessException.rule("«" + member.getName() + "» no es un producto vendible: "
                    + "un insumo suelto no puede ser componente ni opción de un combo.");
        }
        if (co.lacava.gestion.menu.domain.ComboCategory.isCombo(member) || hasComposition(member.getId())) {
            throw BusinessException.rule("«" + member.getName()
                    + "» es un combo: no se admiten combos dentro de combos.");
        }
        return member;
    }

    private Product requireProduct(long id) {
        return products.findById(id).orElseThrow(() -> BusinessException.notFound(PRODUCT_NOT_FOUND));
    }

    private Map<Long, Product> byId(Collection<Long> ids) {
        return products.findAllById(ids.stream().filter(java.util.Objects::nonNull).distinct().toList()).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
    }
}
