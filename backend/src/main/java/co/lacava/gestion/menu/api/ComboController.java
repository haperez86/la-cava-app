package co.lacava.gestion.menu.api;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import co.lacava.gestion.menu.application.ComboService;
import co.lacava.gestion.menu.application.ComboService.ComboView;
import co.lacava.gestion.menu.application.ComboService.ComponentData;
import co.lacava.gestion.menu.application.ComboService.GroupData;
import co.lacava.gestion.menu.application.ComboService.OptionData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Composición de un combo (P7): componentes fijos y grupos de opciones; solo el administrador. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Menú")
class ComboController {

    static final String COMPONENTS_REQUIRED = "Los componentes del combo son obligatorios (lista vacía si no hay).";
    static final String GROUPS_REQUIRED = "Los grupos de opciones del combo son obligatorios (lista vacía si no hay).";
    static final String COMPONENT_REQUIRED = "Cada componente debe indicar el producto y la cantidad.";
    static final String GROUP_REQUIRED = "Cada grupo de opciones debe indicar su nombre y sus opciones.";
    static final String OPTION_REQUIRED = "Cada opción debe indicar el producto.";
    static final String PRODUCT_REQUIRED = "El producto es obligatorio.";
    static final String QUANTITY_REQUIRED = "La cantidad es obligatoria.";
    static final String NAME_REQUIRED = "El nombre del grupo es obligatorio.";
    static final String OPTIONS_REQUIRED = "Las opciones del grupo son obligatorias.";

    private final ComboService combos;

    ComboController(ComboService combos) {
        this.combos = combos;
    }

    record ComponentRequest(
            @NotNull(message = PRODUCT_REQUIRED) Long productId,
            @NotNull(message = QUANTITY_REQUIRED) Integer quantity) {
    }

    record OptionRequest(@NotNull(message = PRODUCT_REQUIRED) Long productId, Boolean active) {
    }

    record GroupRequest(
            @NotNull(message = NAME_REQUIRED) String name,
            @NotNull(message = OPTIONS_REQUIRED) List<@NotNull(message = OPTION_REQUIRED) @Valid OptionRequest> options) {
    }

    record ReplaceComboRequest(
            @NotNull(message = COMPONENTS_REQUIRED) List<@NotNull(message = COMPONENT_REQUIRED) @Valid ComponentRequest> components,
            @NotNull(message = GROUPS_REQUIRED) List<@NotNull(message = GROUP_REQUIRED) @Valid GroupRequest> groups) {
    }

    record ComponentResponse(Long productId, String productName, int quantity) {
    }

    record OptionResponse(Long productId, String productName, boolean active) {
    }

    record GroupResponse(Long id, String name, List<OptionResponse> options) {
    }

    record ComboResponse(List<ComponentResponse> components, List<GroupResponse> groups) {
        static ComboResponse from(ComboView view) {
            return new ComboResponse(
                    view.components().stream().map(c -> new ComponentResponse(c.productId(), c.productName(), c.quantity()))
                            .toList(),
                    view.groups().stream().map(g -> new GroupResponse(g.id(), g.name(), g.options().stream()
                            .map(o -> new OptionResponse(o.productId(), o.productName(), o.active())).toList()))
                            .toList());
        }
    }

    record OrderComponentResponse(Long productId, String name, int quantity) {
    }

    record OrderOptionResponse(Long productId, String name, boolean orderable) {
    }

    record OrderGroupResponse(Long id, String name, List<OrderOptionResponse> options) {
    }

    record OrderOptionsResponse(Long productId, String name, List<OrderComponentResponse> components,
            List<OrderGroupResponse> groups) {
    }

    @GetMapping("/combos/{productId}/options")
    @PreAuthorize("hasAnyRole('ADMIN', 'CASHIER', 'WAITER')")
    @Operation(summary = "Componentes y opciones activas del combo para tomar el pedido, con orderable (listas vacías si no tiene composición)")
    OrderOptionsResponse orderOptions(@PathVariable long productId) {
        var view = combos.orderOptions(productId);
        return new OrderOptionsResponse(view.productId(), view.name(),
                view.components().stream()
                        .map(c -> new OrderComponentResponse(c.productId(), c.productName(), c.quantity())).toList(),
                view.groups().stream().map(g -> new OrderGroupResponse(g.id(), g.name(), g.options().stream()
                        .map(o -> new OrderOptionResponse(o.productId(), o.name(), o.orderable())).toList())).toList());
    }

    @GetMapping("/products/{id}/combo")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Composición del combo: componentes fijos y grupos de opciones (listas vacías si no tiene)")
    ComboResponse get(@PathVariable long id) {
        return ComboResponse.from(combos.get(id));
    }

    @PutMapping("/products/{id}/combo")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Reemplaza la composición del combo; listas vacías la quitan")
    ComboResponse replace(@PathVariable long id, @Valid @RequestBody ReplaceComboRequest request) {
        List<ComponentData> components = request.components().stream()
                .map(c -> new ComponentData(c.productId(), c.quantity())).toList();
        List<GroupData> groups = request.groups().stream().map(g -> new GroupData(g.name(),
                g.options().stream().map(o -> new OptionData(o.productId(), o.active())).toList())).toList();
        return ComboResponse.from(combos.replace(id, components, groups));
    }
}
