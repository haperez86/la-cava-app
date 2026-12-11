package co.lacava.gestion.inventory.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import co.lacava.gestion.inventory.application.InventoryService;
import co.lacava.gestion.support.PortionsApiTest;
import tools.jackson.databind.JsonNode;

/** P8: entrada por presentaciones o porciones, listado con presentaciones derivadas, ajuste, vencimiento e invariante. */
class PortionsInventoryIntegrationTest extends PortionsApiTest {

    @Test
    @DisplayName("P8 entrada por presentaciones: N × razón queda en el lote y en el movimiento LOT_IN")
    void receiveByPresentations() throws Exception {
        long cheese = portionIngredient("Queso mozzarella", "PORTION", 32);

        long lot = receiveOk(cheese, null, 4, TODAY.plusDays(30));

        assertThat(availableOf(lot)).isEqualTo(128);
        assertThat(jdbcTemplate.queryForMap("SELECT quantity_received FROM stock_lot WHERE id = ?", lot))
                .containsEntry("quantity_received", 128);
        assertThat(jdbcTemplate.queryForMap("SELECT type, quantity, previous_stock, new_stock FROM stock_movement"))
                .containsEntry("type", "LOT_IN").containsEntry("quantity", 128)
                .containsEntry("previous_stock", 0).containsEntry("new_stock", 128);
    }

    @Test
    @DisplayName("P8 entrada por cantidad directa: las porciones sueltas se registran tal cual")
    void receiveByLooseQuantity() throws Exception {
        long shot = portionIngredient("Aguardiente (shot)", "SHOT", 20);

        long lot = receiveOk(shot, 7, null, TODAY.plusDays(30));

        assertThat(availableOf(lot)).isEqualTo(7);
        assertThat(count("SELECT quantity FROM stock_movement WHERE lot_id = ?", lot)).isEqualTo(7);
    }

    @Test
    @DisplayName("P8 enviar cantidad y presentaciones a la vez, o ninguna de las dos, es 400 con mensaje claro y no registra nada")
    void quantityAndPresentationsAreExclusive() throws Exception {
        long cheese = portionIngredient("Queso", "PORTION", 32);

        receive(cheese, 5, 2, TODAY.plusDays(30)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value(InventoryService.QUANTITY_OR_PRESENTATIONS_BOTH));
        receive(cheese, null, null, TODAY.plusDays(30)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value(InventoryService.QUANTITY_OR_PRESENTATIONS_REQUIRED));
        receive(cheese, null, 0, TODAY.plusDays(30)).andExpect(status().isBadRequest());
        assertThat(count("SELECT count(*) FROM stock_lot")).isZero();
        assertThat(count("SELECT count(*) FROM stock_movement")).isZero();
    }

    @Test
    @DisplayName("P8 presentaciones en un producto sin razón configurada es 422; sin porciones la entrada por cantidad sigue igual")
    void presentationsRequireConfiguredRatio() throws Exception {
        long beer = createProduct(productBody("Cerveza", true, true, null, null));

        receive(beer, null, 3, TODAY.plusDays(30)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(InventoryService.NO_PORTIONS_CONFIGURED));
        assertThat(count("SELECT count(*) FROM stock_lot")).isZero();

        long lot = receiveOk(beer, 24, null, TODAY.plusDays(30));
        assertThat(availableOf(lot)).isEqualTo(24);
    }

    @Test
    @DisplayName("P8 presentaciones × razón que desborda un entero es 422 y no registra nada")
    void presentationsOverflowIsRejected() throws Exception {
        long cheese = portionIngredient("Queso", "PORTION", 32);

        receive(cheese, null, 100_000_000, TODAY.plusDays(30)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(InventoryService.PRESENTATIONS_OVERFLOW));
        assertThat(count("SELECT count(*) FROM stock_lot")).isZero();
    }

    @Test
    @DisplayName("P8 listado: porciones disponibles, presentaciones equivalentes (floor) y sueltas; nulos sin porciones; sin campos de costo")
    void listingDerivesPresentations() throws Exception {
        long cheese = portionIngredient("Queso mozzarella", "PORTION", 32);
        long beer = createProduct(productBody("Cerveza", true, true, null, null));
        receiveOk(cheese, 100, null, TODAY.plusDays(30));
        receiveOk(beer, 24, null, TODAY.plusDays(30));

        String body = as("admin", get("/api/v1/inventory").param("size", "50"), null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode rows = json.readTree(body).get("content");
        JsonNode cheeseRow = null;
        JsonNode beerRow = null;
        for (JsonNode row : rows) {
            if (row.get("productId").asLong() == cheese) {
                cheeseRow = row;
            } else if (row.get("productId").asLong() == beer) {
                beerRow = row;
            }
        }
        assertThat(cheeseRow).isNotNull();
        assertThat(cheeseRow.get("available").asInt()).isEqualTo(100);
        assertThat(cheeseRow.get("portionKind").asString()).isEqualTo("PORTION");
        assertThat(cheeseRow.get("portionsPerPresentation").asInt()).isEqualTo(32);
        assertThat(cheeseRow.get("presentationsAvailable").asInt()).isEqualTo(3);
        assertThat(cheeseRow.get("looseQuantity").asInt()).isEqualTo(4);
        assertThat(beerRow).isNotNull();
        assertThat(beerRow.get("available").asInt()).isEqualTo(24);
        assertThat(beerRow.get("portionKind").isNull()).isTrue();
        assertThat(beerRow.get("portionsPerPresentation").isNull()).isTrue();
        assertThat(beerRow.get("presentationsAvailable").isNull()).isTrue();
        assertThat(beerRow.get("looseQuantity").isNull()).isTrue();
        // Sin costo por porción o shot: ningún campo de costo en la fila ni en el producto.
        for (JsonNode row : rows) {
            row.propertyNames().forEach(name -> assertThat(name.toLowerCase()).doesNotContain("cost", "price"));
        }
    }

    @Test
    @DisplayName("P8 la respuesta del producto no trae costo por porción ni por shot (solo el costo de compra existente)")
    void productHasNoPortionCost() throws Exception {
        long cheese = portionIngredient("Queso", "PORTION", 32);

        String body = as("admin", get("/api/v1/products").param("q", "Queso"), null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode product = json.readTree(body).get("content").get(0);
        assertThat(product.get("id").asLong()).isEqualTo(cheese);
        product.propertyNames().forEach(name -> {
            if (name.toLowerCase().contains("cost")) {
                assertThat(name).isEqualTo("purchaseCost");
            }
        });
        assertThat(jdbcTemplate.queryForList("SELECT column_name FROM information_schema.columns "
                + "WHERE table_schema = current_schema() AND table_name IN ('product', 'stock_lot', "
                + "'stock_movement') AND column_name LIKE '%cost%'", String.class)).containsExactly("purchase_cost");
    }

    @Test
    @DisplayName("P8 ajuste por conteo (D73) en porciones, entradas, baja por vencimiento y salida manual: Σ lotes = Σ movimientos")
    void invariantHoldsAcrossAllMovements() throws Exception {
        long cheese = portionIngredient("Queso", "PORTION", 32);
        long lotA = receiveOk(cheese, null, 2, TODAY.plusDays(20));          // 64
        long lotB = receiveOk(cheese, 10, null, TODAY.plusDays(5));          // 10, vence antes
        assertThat(lotSum(cheese)).isEqualTo(movementSum(cheese)).isEqualTo(74);

        as("admin", post("/api/v1/inventory/adjustments"),
                Map.of("productId", cheese, "countedStock", 60, "reason", "Conteo")).andExpect(status().isOk())
                .andExpect(jsonPath("$.delta").value(-14));
        assertThat(availableOf(lotB)).isZero();          // FEFO: primero el lote que vence antes
        assertThat(availableOf(lotA)).isEqualTo(60);
        assertThat(lotSum(cheese)).isEqualTo(movementSum(cheese)).isEqualTo(60);

        as("admin", post("/api/v1/inventory/adjustments"),
                Map.of("productId", cheese, "countedStock", 70, "reason", "Conteo", "expiresOn",
                        TODAY.plusDays(40).toString())).andExpect(status().isOk());
        assertThat(lotSum(cheese)).isEqualTo(movementSum(cheese)).isEqualTo(70);

        // Un lote vence: la baja deja la existencia vencida en 0 y registra su movimiento.
        jdbcTemplate.update("UPDATE stock_lot SET expires_on = ? WHERE id = ?", TODAY.minusDays(1), lotA);
        as("admin", post("/api/v1/inventory/expired/write-off"), null).andExpect(status().isOk());
        assertThat(lotSum(cheese)).isEqualTo(movementSum(cheese)).isEqualTo(10);
        assertThat(count("SELECT count(*) FROM stock_movement WHERE type = 'EXPIRED_WRITE_OFF'")).isEqualTo(1);
    }

    @Test
    @DisplayName("P8 regresión: un insumo en g/ml sin porciones mantiene entrada, ajuste D73, vencimiento y listado")
    void plainIngredientBehavesAsBefore() throws Exception {
        long flour = plainIngredient("Harina", "g");
        long lot = receiveOk(flour, 1000, null, TODAY.plusDays(10));
        assertThat(availableOf(lot)).isEqualTo(1000);

        as("admin", post("/api/v1/inventory/adjustments"),
                Map.of("productId", flour, "countedStock", 900, "reason", "Conteo")).andExpect(status().isOk());
        assertThat(availableOf(lot)).isEqualTo(900);

        as("admin", get("/api/v1/inventory").param("q", "Harina"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].available").value(900))
                .andExpect(jsonPath("$.content[0].presentationsAvailable").doesNotExist())
                .andExpect(jsonPath("$.content[0].looseQuantity").doesNotExist());

        jdbcTemplate.update("UPDATE stock_lot SET expires_on = ? WHERE id = ?", TODAY.minusDays(1), lot);
        as("admin", post("/api/v1/inventory/expired/write-off"), null).andExpect(status().isOk());
        assertThat(availableOf(lot)).isZero();
        assertThat(lotSum(flour)).isEqualTo(movementSum(flour)).isZero();
    }
}
