package co.lacava.gestion.menu.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import co.lacava.gestion.menu.application.ProductService;
import co.lacava.gestion.support.PortionsApiTest;

/** P8: alta y edición de productos contados en porciones o shots, y las salvaguardas de conversión y cambio (422). */
class ProductPortionsIntegrationTest extends PortionsApiTest {

    private static final String PRODUCTS = "/api/v1/products";

    @Test
    @DisplayName("P8 alta con PORTION: guarda tipo y razón, fija la unidad de control en «Porción» aunque se envíe otra y los devuelve")
    void createPortionProduct() throws Exception {
        Map<String, Object> body = productBody("Queso mozzarella", true, false, "PORTION", 32);
        body.put("controlUnit", "g");
        body.put("purchasePresentation", "500 gr");

        as("admin", post(PRODUCTS), body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.portionKind").value("PORTION"))
                .andExpect(jsonPath("$.portionsPerPresentation").value(32))
                .andExpect(jsonPath("$.controlUnit").value("Porción"))
                .andExpect(jsonPath("$.purchasePresentation").value("500 gr"));
        assertThat(jdbcTemplate.queryForMap("SELECT portion_kind, portions_per_presentation, control_unit "
                + "FROM product")).containsEntry("portion_kind", "PORTION")
                .containsEntry("portions_per_presentation", 32).containsEntry("control_unit", "Porción");
    }

    @Test
    @DisplayName("P8 alta con SHOT: la unidad de control queda en «Shot» y la razón son los shots por botella")
    void createShotProduct() throws Exception {
        as("admin", post(PRODUCTS), productBody("Aguardiente (shot)", true, false, "SHOT", 20))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.portionKind").value("SHOT"))
                .andExpect(jsonPath("$.portionsPerPresentation").value(20))
                .andExpect(jsonPath("$.controlUnit").value("Shot"));
    }

    @Test
    @DisplayName("P8 sin tipo ni razón el producto es el de siempre: campos nulos y unidad libre")
    void plainProductUnchanged() throws Exception {
        Map<String, Object> body = productBody("Cerveza", true, true, null, null);
        body.put("controlUnit", "botella");
        as("admin", post(PRODUCTS), body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.portionKind").doesNotExist())
                .andExpect(jsonPath("$.portionsPerPresentation").doesNotExist())
                .andExpect(jsonPath("$.controlUnit").value("botella"));
    }

    @Test
    @DisplayName("P8 combinaciones inválidas: solo tipo, solo razón, tipo desconocido o razón 0 se rechazan con 400 por campo")
    void invalidCombinationsAreRejected() throws Exception {
        as("admin", post(PRODUCTS), productBody("Solo tipo", true, false, "PORTION", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value(ProductService.PORTIONS_BOTH_OR_NONE));
        as("admin", post(PRODUCTS), productBody("Solo razón", true, false, null, 5))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value(ProductService.PORTIONS_BOTH_OR_NONE));
        as("admin", post(PRODUCTS), productBody("Tipo raro", true, false, "BOTTLE", 5))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("portionKind"));
        as("admin", post(PRODUCTS), productBody("Razón cero", true, false, "SHOT", 0))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("portionsPerPresentation"));
        assertThat(count("SELECT count(*) FROM product")).isZero();
    }

    @Test
    @DisplayName("P8 las porciones y los shots exigen control de existencias: tracksStock=false con tipo y razón es 422")
    void portionsRequireTrackedStock() throws Exception {
        as("admin", post(PRODUCTS), productBody("Shot sin stock", false, true, "SHOT", 20))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(ProductService.PORTIONS_NEED_STOCK));
        assertThat(count("SELECT count(*) FROM product")).isZero();

        long id = portionIngredient("Queso", "PORTION", 32);
        Map<String, Object> body = productBody("Queso", false, false, "PORTION", 32);
        as("admin", put(PRODUCTS + "/" + id), body).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(ProductService.PORTIONS_NEED_STOCK));
    }

    @Test
    @DisplayName("P8 un producto recién creado, sin movimientos ni existencias, puede ajustar la razón, cambiar de tipo y quitar las porciones")
    void freshProductCanBeReconfigured() throws Exception {
        long id = portionIngredient("Queso", "PORTION", 32);

        as("admin", put(PRODUCTS + "/" + id), productBody("Queso", true, false, "PORTION", 25))
                .andExpect(status().isOk()).andExpect(jsonPath("$.portionsPerPresentation").value(25));
        as("admin", put(PRODUCTS + "/" + id), productBody("Queso", true, false, "SHOT", 25))
                .andExpect(status().isOk()).andExpect(jsonPath("$.controlUnit").value("Shot"));
        as("admin", put(PRODUCTS + "/" + id), productBody("Queso", true, false, null, null))
                .andExpect(status().isOk()).andExpect(jsonPath("$.portionKind").doesNotExist())
                .andExpect(jsonPath("$.controlUnit").value("UNIDAD"));
    }

    @Test
    @DisplayName("P8 convertir a porciones un producto con existencias es 422 y no cambia nada")
    void convertingProductWithStockIsRejected() throws Exception {
        long id = createProduct(productBody("Queso", true, false, null, null));
        receiveOk(id, 10, null, TODAY.plusDays(30));

        as("admin", put(PRODUCTS + "/" + id), productBody("Queso", true, false, "PORTION", 32))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(ProductService.PORTIONS_CONVERT_BLOCKED));
        assertThat(jdbcTemplate.queryForList("SELECT portion_kind FROM product WHERE id = ?", String.class, id))
                .containsOnlyNulls();
    }

    @Test
    @DisplayName("P8 convertir un producto con movimientos aunque su existencia sea 0 es 422")
    void convertingProductWithMovementsIsRejected() throws Exception {
        long id = createProduct(productBody("Queso", true, false, null, null));
        receiveOk(id, 10, null, TODAY.plusDays(30));
        as("admin", post("/api/v1/inventory/adjustments"),
                Map.of("productId", id, "countedStock", 0, "reason", "Conteo")).andExpect(status().isOk());
        assertThat(lotSum(id)).isZero();

        as("admin", put(PRODUCTS + "/" + id), productBody("Queso", true, false, "PORTION", 32))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(ProductService.PORTIONS_CONVERT_BLOCKED));
    }

    @Test
    @DisplayName("P8 convertir un producto que es insumo de una receta es 422")
    void convertingIngredientOfRecipeIsRejected() throws Exception {
        long ingredient = createProduct(productBody("Queso", true, false, null, null));
        long dish = createProduct(productBody("Tabla", false, true, null, null));
        as("admin", put(PRODUCTS + "/" + dish + "/recipe"),
                Map.of("lines", List.of(Map.of("ingredientId", ingredient, "quantity", 2))))
                .andExpect(status().isOk());

        as("admin", put(PRODUCTS + "/" + ingredient), productBody("Queso", true, false, "PORTION", 32))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(ProductService.PORTIONS_CONVERT_BLOCKED));
    }

    @Test
    @DisplayName("P8 convertir un producto sin existencias, movimientos ni recetas sí se permite")
    void convertingEmptyProductIsAllowed() throws Exception {
        long id = createProduct(productBody("Queso", true, false, null, null));

        as("admin", put(PRODUCTS + "/" + id), productBody("Queso", true, false, "PORTION", 32))
                .andExpect(status().isOk()).andExpect(jsonPath("$.portionKind").value("PORTION"))
                .andExpect(jsonPath("$.controlUnit").value("Porción"));
    }

    @Test
    @DisplayName("P8 con existencias o movimientos no se puede cambiar la razón, el tipo ni quitar las porciones (422) y nada cambia")
    void changingConfiguredProductWithHistoryIsRejected() throws Exception {
        long id = portionIngredient("Queso", "PORTION", 32);
        receiveOk(id, null, 2, TODAY.plusDays(30));

        as("admin", put(PRODUCTS + "/" + id), productBody("Queso", true, false, "PORTION", 25))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(ProductService.PORTIONS_CHANGE_BLOCKED));
        as("admin", put(PRODUCTS + "/" + id), productBody("Queso", true, false, "SHOT", 32))
                .andExpect(status().isUnprocessableContent());
        as("admin", put(PRODUCTS + "/" + id), productBody("Queso", true, false, null, null))
                .andExpect(status().isUnprocessableContent());
        assertThat(jdbcTemplate.queryForMap("SELECT portion_kind, portions_per_presentation FROM product"))
                .containsEntry("portion_kind", "PORTION").containsEntry("portions_per_presentation", 32);

        // Aun con la existencia en 0, el historial de movimientos sigue bloqueando el cambio.
        as("admin", post("/api/v1/inventory/adjustments"),
                Map.of("productId", id, "countedStock", 0, "reason", "Conteo")).andExpect(status().isOk());
        as("admin", put(PRODUCTS + "/" + id), productBody("Queso", true, false, "PORTION", 25))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    @DisplayName("P8 reenviar los mismos valores con historial no falla: la edición normal (nombre, precio) sigue funcionando")
    void resendingSameValuesWithHistoryIsAllowed() throws Exception {
        long id = portionIngredient("Queso", "PORTION", 32);
        receiveOk(id, null, 2, TODAY.plusDays(30));

        Map<String, Object> body = new HashMap<>(productBody("Queso azul", true, false, "PORTION", 32));
        body.put("price", 18000);
        as("admin", put(PRODUCTS + "/" + id), body).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Queso azul")).andExpect(jsonPath("$.portionsPerPresentation").value(32))
                .andExpect(jsonPath("$.controlUnit").value("Porción"));
    }

    @Test
    @DisplayName("P8 regresión: un producto sin porciones con existencias se edita como siempre")
    void plainProductWithStockEditsAsBefore() throws Exception {
        long id = createProduct(productBody("Cerveza", true, true, null, null));
        receiveOk(id, 24, null, TODAY.plusDays(30));

        as("admin", put(PRODUCTS + "/" + id), productBody("Cerveza Club", true, true, null, null))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Cerveza Club"))
                .andExpect(jsonPath("$.available").value(24));
    }
}
