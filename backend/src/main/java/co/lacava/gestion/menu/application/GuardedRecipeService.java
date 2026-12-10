package co.lacava.gestion.menu.application;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.menu.application.RecipeService.LineData;
import co.lacava.gestion.menu.application.RecipeService.RecipeLineView;

/**
 * Guardar una receta con la exclusión de combos (P7) en una sola transacción: bloquea el producto, comprueba que no
 * tenga composición y delega en {@link RecipeService}, que no se modifica. Quitar la receta (lista vacía) no se guarda.
 */
@Service
public class GuardedRecipeService {

    private final RecipeService recipes;
    private final ComboService combos;

    public GuardedRecipeService(RecipeService recipes, ComboService combos) {
        this.recipes = recipes;
        this.combos = combos;
    }

    @Transactional
    public List<RecipeLineView> replace(long productId, List<LineData> data) {
        if (!data.isEmpty()) {
            combos.assertNoComposition(productId);
        }
        return recipes.replace(productId, data);
    }
}
