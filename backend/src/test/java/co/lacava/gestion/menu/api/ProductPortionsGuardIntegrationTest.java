package co.lacava.gestion.menu.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import co.lacava.gestion.menu.application.ProductService;
import co.lacava.gestion.support.PortionsApiTest;

/** P8: huecos del guard de edición (revisión de la Fase 3): tracksStock=false, lote inicial y lotes en cero con historial. */
class ProductPortionsGuardIntegrationTest extends PortionsApiTest {

    private static final String PRODUCTS = "/api/v1/products";

    @Test
    @DisplayName("P8 guard (a): desactivar tracksStock enviando tipo y razón nulos en un producto con porciones e historial es 422 y no cambia nada")
    void turningOffTrackingByClearingPortionsIsBlocked() throws Exception {
        long id = portionIngredient("Queso", "PORTION", 32);
        receiveOk(id, null, 2, TODAY.plusDays(30));

        as("admin", put(PRODUCTS + "/" + id), productBody("Queso", false, false, null, null))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(ProductService.PORTIONS_CHANGE_BLOCKED));
        assertThat(jdbcTemplate.queryForMap("SELECT tracks_stock, portion_kind, portions_per_presentation, "
                + "control_unit FROM product WHERE id = ?", id)).containsEntry("tracks_stock", true)
                .containsEntry("portion_kind", "PORTION").containsEntry("portions_per_presentation", 32)
                .containsEntry("control_unit", "Porción");

        // Conservando tipo y razón, tracksStock=false tampoco pasa.
        as("admin", put(PRODUCTS + "/" + id), productBody("Queso", false, false, "PORTION", 32))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(ProductService.PORTIONS_NEED_STOCK));
        assertThat(lotSum(id)).isEqualTo(movementSum(id)).isEqualTo(64);
    }

    @Test
    @DisplayName("P8 guard (b): un producto con porciones creado con lote inicial no puede cambiar razón ni tipo (422); reenviar lo mismo sí")
    void productCreatedWithInitialLotIsGuarded() throws Exception {
        Map<String, Object> body = productBody("Aguardiente (shot)", true, false, "SHOT", 20);
        body.put("initialLot", Map.of("quantity", 20, "expiresOn", TODAY.plusDays(60).toString()));
        long id = idOf(as("admin", post(PRODUCTS), body).andExpect(status().isCreated()));
        assertThat(lotSum(id)).isEqualTo(movementSum(id)).isEqualTo(20);

        as("admin", put(PRODUCTS + "/" + id), productBody("Aguardiente (shot)", true, false, "SHOT", 25))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(ProductService.PORTIONS_CHANGE_BLOCKED));
        as("admin", put(PRODUCTS + "/" + id), productBody("Aguardiente (shot)", true, false, "PORTION", 20))
                .andExpect(status().isUnprocessableContent());
        as("admin", put(PRODUCTS + "/" + id), productBody("Aguardiente (shot)", true, false, null, null))
                .andExpect(status().isUnprocessableContent());
        as("admin", put(PRODUCTS + "/" + id), productBody("Aguardiente doble", true, false, "SHOT", 20))
                .andExpect(status().isOk()).andExpect(jsonPath("$.portionsPerPresentation").value(20));
    }

    @Test
    @DisplayName("P8 guard (c): con el lote en 0 pero con movimientos, cambiar razón o tipo, quitar las porciones o convertir un producto plano es 422")
    void zeroStockWithMovementsStillBlocks() throws Exception {
        long portions = portionIngredient("Queso", "PORTION", 32);
        receiveOk(portions, null, 1, TODAY.plusDays(30));
        long plain = createProduct(productBody("Harina", true, false, null, null));
        receiveOk(plain, 10, null, TODAY.plusDays(30));
        for (long id : new long[] {portions, plain}) {
            as("admin", post("/api/v1/inventory/adjustments"),
                    Map.of("productId", id, "countedStock", 0, "reason", "Conteo")).andExpect(status().isOk());
            assertThat(lotSum(id)).isZero();
            assertThat(count("SELECT count(*) FROM stock_lot WHERE product_id = ? AND quantity_available = 0", id))
                    .isEqualTo(1);
            assertThat(count("SELECT count(*) FROM stock_movement WHERE product_id = ?", id)).isGreaterThan(1);
        }

        as("admin", put(PRODUCTS + "/" + portions), productBody("Queso", true, false, "PORTION", 25))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(ProductService.PORTIONS_CHANGE_BLOCKED));
        as("admin", put(PRODUCTS + "/" + portions), productBody("Queso", true, false, "SHOT", 32))
                .andExpect(status().isUnprocessableContent());
        as("admin", put(PRODUCTS + "/" + portions), productBody("Queso", true, false, null, null))
                .andExpect(status().isUnprocessableContent());
        as("admin", put(PRODUCTS + "/" + plain), productBody("Harina", true, false, "PORTION", 10))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(ProductService.PORTIONS_CONVERT_BLOCKED));
        assertThat(jdbcTemplate.queryForList("SELECT portion_kind FROM product WHERE id = ?", String.class, plain))
                .containsOnlyNulls();
    }
}
