package co.lacava.gestion.orders.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;

import co.lacava.gestion.support.PortionsApiTest;

/** P8: venta de preparaciones y shots que descuentan porciones enteras; FEFO, cancelación, carrera e idempotencia. */
class OrderPortionsIntegrationTest extends PortionsApiTest {

    private static final String ORDERS = "/api/v1/orders";

    private long table;
    private long cheese;
    private long liquor;
    private long board;
    private long shot;

    @BeforeEach
    void setUp() throws Exception {
        table = idOf(as("admin", post("/api/v1/tables"), Map.of("number", 1)).andExpect(status().isCreated()));
        // Insumos contados en porciones y shots; preparaciones vendibles sin control propio, con receta.
        cheese = portionIngredient("Queso mozzarella", "PORTION", 32);
        liquor = portionIngredient("Aguardiente", "SHOT", 20);
        board = createProduct(productBody("Mini tabla", false, true, null, null));
        shot = createProduct(productBody("Shot de aguardiente", false, true, null, null));
        recipe(board, cheese, 2);
        recipe(shot, liquor, 1);
    }

    @Test
    @DisplayName("P8 vender una preparación descuenta porciones enteras en FEFO entre dos lotes y deja SALE y order_item_lot por lote")
    void saleConsumesPortionsInFefoOrder() throws Exception {
        long early = receiveOk(cheese, 3, null, TODAY.plusDays(5));
        long late = receiveOk(cheese, null, 1, TODAY.plusDays(30));       // 32 porciones

        long order = createOrder(Map.of(board, 2));                          // 2 × 2 = 4 porciones

        assertThat(availableOf(early)).isZero();
        assertThat(availableOf(late)).isEqualTo(31);
        assertThat(jdbcTemplate.queryForList(
                "SELECT lot_id, quantity, order_id FROM stock_movement WHERE type = 'SALE' ORDER BY lot_id"))
                .extracting(r -> ((Number) r.get("lot_id")).longValue(), r -> ((Number) r.get("quantity")).intValue(),
                        r -> ((Number) r.get("order_id")).longValue())
                .containsExactly(tuple(early, -3, order), tuple(late, -1, order));
        assertThat(jdbcTemplate.queryForList("""
                SELECT oil.lot_id, oil.quantity FROM order_item_lot oil
                JOIN order_item oi ON oi.id = oil.order_item_id WHERE oi.order_id = ? ORDER BY oil.lot_id""", order))
                .extracting(r -> ((Number) r.get("lot_id")).longValue(), r -> ((Number) r.get("quantity")).intValue())
                .containsExactly(tuple(early, 3), tuple(late, 1));
        assertThat(lotSum(cheese)).isEqualTo(movementSum(cheese)).isEqualTo(31);
    }

    @Test
    @DisplayName("P8 cancelar devuelve las porciones a los lotes originales, una sola vez, y el invariante se mantiene")
    void cancelReturnsPortionsToOriginalLotsOnce() throws Exception {
        long early = receiveOk(cheese, 3, null, TODAY.plusDays(5));
        long late = receiveOk(cheese, null, 1, TODAY.plusDays(30));
        long order = createOrder(Map.of(board, 2));

        as("camila", post(ORDERS + "/" + order + "/cancel"), Map.of("reason", "Cliente se fue"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));

        assertThat(availableOf(early)).isEqualTo(3);
        assertThat(availableOf(late)).isEqualTo(32);
        assertThat(jdbcTemplate.queryForList(
                "SELECT lot_id, quantity FROM stock_movement WHERE type = 'ORDER_CANCEL_RETURN' ORDER BY lot_id"))
                .extracting(r -> ((Number) r.get("lot_id")).longValue(), r -> ((Number) r.get("quantity")).intValue())
                .containsExactly(tuple(early, 3), tuple(late, 1));

        as("camila", post(ORDERS + "/" + order + "/cancel"), Map.of("reason", "Otra vez"))
                .andExpect(status().isConflict());
        assertThat(availableOf(late)).isEqualTo(32);
        assertThat(count("SELECT count(*) FROM stock_movement WHERE type = 'ORDER_CANCEL_RETURN'")).isEqualTo(2);
        assertThat(lotSum(cheese)).isEqualTo(movementSum(cheese)).isEqualTo(35);
    }

    @Test
    @DisplayName("P8 vender shots: un producto sin stock con receta «1 × licor» descuenta shots enteros y deja SALE y order_item_lot")
    void sellingShotsConsumesShots() throws Exception {
        long bottle = receiveOk(liquor, null, 2, TODAY.plusDays(60));      // 40 shots

        long order = createOrder(Map.of(shot, 3));

        assertThat(availableOf(bottle)).isEqualTo(37);
        assertThat(jdbcTemplate.queryForList("SELECT product_id, quantity, order_id FROM stock_movement "
                + "WHERE type = 'SALE'")).extracting(r -> ((Number) r.get("product_id")).longValue(),
                        r -> ((Number) r.get("quantity")).intValue(), r -> ((Number) r.get("order_id")).longValue())
                .containsExactly(tuple(liquor, -3, order));
        assertThat(count("SELECT sum(oil.quantity) FROM order_item_lot oil WHERE oil.lot_id = ?", bottle))
                .isEqualTo(3);
        assertThat(lotSum(liquor)).isEqualTo(movementSum(liquor)).isEqualTo(37);
    }

    @Test
    @DisplayName("P8 sin porciones suficientes: 422 y ni pedido, ni movimientos, ni cambios de lote")
    void insufficientPortionsRejectsWholeOrder() throws Exception {
        long lot = receiveOk(cheese, 3, null, TODAY.plusDays(5));
        long movementsBefore = count("SELECT count(*) FROM stock_movement");

        as("admin", post(ORDERS), orderBody(Map.of(board, 2))).andExpect(status().isUnprocessableContent());

        assertThat(count("SELECT count(*) FROM customer_order")).isZero();
        assertThat(count("SELECT count(*) FROM order_item_lot")).isZero();
        assertThat(count("SELECT count(*) FROM stock_movement")).isEqualTo(movementsBefore);
        assertThat(availableOf(lot)).isEqualTo(3);
    }

    @Test
    @DisplayName("P8 carrera por las últimas porciones: dos pedidos simultáneos, uno 201 y otro 422, sin pedido parcial y sin stock negativo")
    void lastPortionsRace() throws Exception {
        for (int round = 0; round < 5; round++) {
            long lot = receiveOk(cheese, 2, null, TODAY.plusDays(10 + round));    // alcanza para una sola mini tabla
            long ordersBefore = count("SELECT count(*) FROM customer_order");
            long salesBefore = count("SELECT count(*) FROM stock_movement WHERE type = 'SALE'");

            List<Integer> statuses = race(() -> orderStatus(Map.of(board, 1)), () -> orderStatus(Map.of(board, 1)));

            assertThat(statuses.stream().sorted().toList()).containsExactly(201, 422);
            assertThat(count("SELECT count(*) FROM customer_order")).isEqualTo(ordersBefore + 1);
            assertThat(count("SELECT count(*) FROM stock_movement WHERE type = 'SALE'")).isEqualTo(salesBefore + 1);
            assertThat(availableOf(lot)).isZero();
            assertThat(count("SELECT count(*) FROM stock_lot WHERE quantity_available < 0")).isZero();
            assertThat(lotSum(cheese)).isEqualTo(movementSum(cheese)).isZero();
        }
    }

    @Test
    @DisplayName("P8 reintento con la misma Idempotency-Key: un solo pedido y las porciones se descuentan una vez")
    void idempotentRetryConsumesOnce() throws Exception {
        long lot = receiveOk(cheese, 10, null, TODAY.plusDays(10));
        Map<String, Object> body = orderBody(Map.of(board, 1));

        MockHttpServletResponse first = call(body, "key-portions");
        MockHttpServletResponse retry = call(body, "key-portions");

        assertThat(first.getStatus()).isEqualTo(201);
        assertThat(retry.getStatus()).isEqualTo(201);
        assertThat(retry.getHeader("Idempotency-Replayed")).isEqualTo("true");
        assertThat(count("SELECT count(*) FROM customer_order")).isEqualTo(1);
        assertThat(availableOf(lot)).isEqualTo(8);
        assertThat(count("SELECT count(*) FROM stock_movement WHERE type = 'SALE'")).isEqualTo(1);
    }

    @Test
    @DisplayName("P8 regresión: un producto directo sin porciones (cerveza) se vende y se cancela como siempre")
    void plainTrackedProductStillSells() throws Exception {
        long beer = createProduct(productBody("Cerveza", true, true, null, null));
        long lot = receiveOk(beer, 10, null, TODAY.plusDays(30));

        long order = createOrder(Map.of(beer, 3));
        assertThat(availableOf(lot)).isEqualTo(7);
        as("camila", post(ORDERS + "/" + order + "/cancel"), Map.of("reason", "Error")).andExpect(status().isOk());

        assertThat(availableOf(lot)).isEqualTo(10);
        assertThat(lotSum(beer)).isEqualTo(movementSum(beer)).isEqualTo(10);
    }

    // ---------- apoyo ----------

    private void recipe(long productId, long ingredientId, int quantity) throws Exception {
        as("admin", put("/api/v1/products/" + productId + "/recipe"),
                Map.of("lines", List.of(Map.of("ingredientId", ingredientId, "quantity", quantity))))
                .andExpect(status().isOk());
    }

    private long createOrder(Map<Long, Integer> quantities) throws Exception {
        return idOf(as("admin", post(ORDERS), orderBody(quantities)).andExpect(status().isCreated()));
    }

    private int orderStatus(Map<Long, Integer> quantities) throws Exception {
        return as("admin", post(ORDERS), orderBody(quantities)).andReturn().getResponse().getStatus();
    }

    private MockHttpServletResponse call(Map<String, Object> body, String key) throws Exception {
        return mockMvc.perform(post(ORDERS).header("Authorization", "Bearer " + tokens.get("admin"))
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andReturn().getResponse();
    }

    private Map<String, Object> orderBody(Map<Long, Integer> quantities) {
        List<Map<String, Object>> items = quantities.entrySet().stream()
                .<Map<String, Object>>map(e -> Map.of("productId", e.getKey(), "quantity", e.getValue())).toList();
        Map<String, Object> body = new HashMap<>();
        body.put("tableId", table);
        body.put("waiterId", lauraId);
        body.put("items", items);
        return body;
    }

    private static List<Integer> race(ThrowingSupplier... tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.length);
        try {
            CountDownLatch ready = new CountDownLatch(tasks.length);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            for (ThrowingSupplier task : tasks) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return task.get();
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            List<Integer> results = new ArrayList<>();
            for (Future<Integer> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    @FunctionalInterface
    private interface ThrowingSupplier {
        Integer get() throws Exception;
    }
}
