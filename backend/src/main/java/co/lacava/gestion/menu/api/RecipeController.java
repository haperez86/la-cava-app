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
import co.lacava.gestion.menu.application.RecipeService;
import co.lacava.gestion.menu.application.RecipeService.LineData;
import co.lacava.gestion.menu.application.RecipeService.RecipeLineView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Receta de un producto (P6): solo el administrador la consulta y la edita. */
@RestController
@RequestMapping("/api/v1/products/{id}/recipe")
@Tag(name = "Menú")
class RecipeController {

    static final String LINES_REQUIRED = "Las líneas de la receta son obligatorias (lista vacía para quitarla).";
    static final String LINE_REQUIRED = "Cada línea de la receta debe indicar el insumo y la cantidad.";
    static final String INGREDIENT_REQUIRED = "El insumo es obligatorio.";
    static final String QUANTITY_REQUIRED = "La cantidad es obligatoria.";

    private final RecipeService recipes;
    private final ComboService combos;

    RecipeController(RecipeService recipes, ComboService combos) {
        this.recipes = recipes;
        this.combos = combos;
    }

    record LineRequest(
            @NotNull(message = INGREDIENT_REQUIRED) Long ingredientId,
            @NotNull(message = QUANTITY_REQUIRED) Integer quantity) {
    }

    record ReplaceRecipeRequest(@NotNull(message = LINES_REQUIRED) List<@NotNull(message = LINE_REQUIRED) @Valid LineRequest> lines) {
    }

    record LineResponse(Long ingredientId, String ingredientName, String unit, int quantity) {
        static LineResponse from(RecipeLineView view) {
            return new LineResponse(view.ingredientId(), view.ingredientName(), view.unit(), view.quantity());
        }
    }

    record RecipeResponse(Long productId, List<LineResponse> lines) {
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Receta del producto: sus insumos con cantidad y unidad (lista vacía si no tiene)")
    RecipeResponse get(@PathVariable long id) {
        return response(id, recipes.get(id));
    }

    @PutMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Reemplaza la receta del producto; lista vacía la quita")
    RecipeResponse replace(@PathVariable long id, @Valid @RequestBody ReplaceRecipeRequest request) {
        if (!request.lines().isEmpty()) {
            combos.assertNoComposition(id); // P7: un combo con composición no admite receta; quitarla sí se permite
        }
        List<LineData> data = request.lines().stream().map(l -> new LineData(l.ingredientId(), l.quantity())).toList();
        return response(id, recipes.replace(id, data));
    }

    private static RecipeResponse response(long id, List<RecipeLineView> views) {
        return new RecipeResponse(id, views.stream().map(LineResponse::from).toList());
    }
}
