package co.lacava.gestion.menu.application;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.menu.domain.Product;
import co.lacava.gestion.menu.domain.RecipeLine;
import co.lacava.gestion.menu.infrastructure.ProductRepository;
import co.lacava.gestion.menu.infrastructure.RecipeLineRepository;
import co.lacava.gestion.shared.error.BusinessException;

/**
 * Recetas de las preparaciones (P6). Una receta son las líneas de un producto; planas (un insumo no tiene receta
 * propia) y solo sobre productos que no controlan existencias, para no descontar dos veces. El consumo lo hace
 * {@code OrderService.create} con {@code InventoryService.consume}; aquí solo se guarda y consulta.
 */
@Service
public class RecipeService {

    /** Tope de cantidad por línea: evita desbordes al multiplicar por la cantidad del ítem (máx. 999). */
    public static final int LINE_QUANTITY_MAX = 100_000;
    public static final String PRODUCT_NOT_FOUND = "El producto no existe.";
    public static final String INGREDIENT_NOT_FOUND = "El insumo no existe.";
    public static final String QUANTITY_POSITIVE = "La cantidad del insumo debe ser un entero mayor que 0.";
    public static final String QUANTITY_TOO_LARGE = "La cantidad del insumo es demasiado grande (máximo "
            + LINE_QUANTITY_MAX + ").";
    public static final String SELF_INGREDIENT = "Un producto no puede ser insumo de su propia receta.";
    public static final String PRODUCT_TRACKS_STOCK = "Un producto que controla existencias no admite receta: "
            + "desactiva primero el control de existencias.";
    public static final String TRACKS_STOCK_WITH_RECIPE = "Un producto con receta no puede controlar existencias: "
            + "quita primero la receta.";

    private final RecipeLineRepository lines;
    private final ProductRepository products;

    public RecipeService(RecipeLineRepository lines, ProductRepository products) {
        this.lines = lines;
        this.products = products;
    }

    /** Ingrediente pedido en un PUT. */
    public record LineData(Long ingredientId, Integer quantity) {
    }

    /** Línea de receta para consultar: el insumo con su unidad de control. */
    public record RecipeLineView(Long ingredientId, String ingredientName, String unit, int quantity) {
    }

    /** Línea de receta para el consumo de un pedido. */
    public record IngredientNeed(Long ingredientId, int quantity) {
    }

    @Transactional(readOnly = true)
    public List<RecipeLineView> get(long productId) {
        requireProduct(productId);
        List<RecipeLine> recipe = lines.findByProductIdOrderByIdAsc(productId);
        Map<Long, Product> ingredients = byId(recipe.stream().map(RecipeLine::getIngredientId).toList());
        return recipe.stream().map(l -> {
            Product ingredient = ingredients.get(l.getIngredientId());
            return new RecipeLineView(ingredient.getId(), ingredient.getName(), ingredient.getControlUnit(),
                    l.getQuantity());
        }).toList();
    }

    /** Reemplaza todas las líneas; lista vacía = quita la receta. Cualquier regla violada → 422 y no cambia nada. */
    @Transactional
    public List<RecipeLineView> replace(long productId, List<LineData> data) {
        Product product = requireProduct(productId);
        if (!data.isEmpty()) {
            validate(product, data);
        }
        lines.deleteByProductId(productId);
        List<RecipeLine> saved = new ArrayList<>(data.size());
        for (LineData line : data) {
            saved.add(new RecipeLine(productId, line.ingredientId(), line.quantity()));
        }
        lines.saveAll(saved);
        return get(productId);
    }

    @Transactional(readOnly = true)
    public boolean hasRecipe(long productId) {
        return lines.existsByProductId(productId);
    }

    /** Recetas de los productos dados (solo los que tienen); para calcular la demanda de insumos de un pedido. */
    @Transactional(readOnly = true)
    public Map<Long, List<IngredientNeed>> recipesOf(Collection<Long> productIds) {
        Map<Long, List<IngredientNeed>> result = new LinkedHashMap<>();
        if (productIds.isEmpty()) {
            return result;
        }
        for (RecipeLine line : lines.findByProductIdInOrderByIdAsc(productIds)) {
            result.computeIfAbsent(line.getProductId(), k -> new ArrayList<>())
                    .add(new IngredientNeed(line.getIngredientId(), line.getQuantity()));
        }
        return result;
    }

    private void validate(Product product, List<LineData> data) {
        if (product.isTracksStock()) {
            throw BusinessException.rule(PRODUCT_TRACKS_STOCK);
        }
        Set<Long> seen = new HashSet<>();
        Map<Long, Product> ingredients = byId(data.stream().map(LineData::ingredientId).toList());
        for (LineData line : data) {
            Product ingredient = ingredients.get(line.ingredientId());
            if (ingredient == null) {
                throw BusinessException.rule(INGREDIENT_NOT_FOUND);
            }
            if (ingredient.getId().equals(product.getId())) {
                throw BusinessException.rule(SELF_INGREDIENT);
            }
            if (!ingredient.isTracksStock()) {
                throw BusinessException.rule("«" + ingredient.getName() + "» no controla existencias: "
                        + "solo un producto que las controle puede ser insumo.");
            }
            if (lines.existsByProductId(ingredient.getId())) {
                throw BusinessException.rule("«" + ingredient.getName()
                        + "» tiene receta propia: no se admiten recetas dentro de recetas.");
            }
            if (line.quantity() == null || line.quantity() <= 0) {
                throw BusinessException.rule(QUANTITY_POSITIVE);
            }
            if (line.quantity() > LINE_QUANTITY_MAX) {
                throw BusinessException.rule(QUANTITY_TOO_LARGE);
            }
            if (!seen.add(line.ingredientId())) {
                throw BusinessException.rule("El insumo «" + ingredient.getName() + "» está repetido en la receta.");
            }
        }
    }

    private Product requireProduct(long id) {
        return products.findById(id).orElseThrow(() -> BusinessException.notFound(PRODUCT_NOT_FOUND));
    }

    private Map<Long, Product> byId(Collection<Long> ids) {
        return products.findAllById(ids.stream().filter(java.util.Objects::nonNull).distinct().toList()).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
    }
}
