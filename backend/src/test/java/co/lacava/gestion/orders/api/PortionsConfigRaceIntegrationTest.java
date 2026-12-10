package co.lacava.gestion.orders.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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

import co.lacava.gestion.support.PortionsApiTest;

/** P8: la edición de tipo y razón frente a entradas y ventas concurrentes del mismo producto (hilos reales). */
class PortionsConfigRaceIntegrationTest extends PortionsApiTest {

    private static final String PRODUCTS = "/api/v1/products";
    private static final int ROUNDS = 6;

    private long table;

    @BeforeEach
    void setUp() throws Exception {
        table = idOf(as("admin", post("/api/v1/tables"), Map.of("number", 1)).andExpect(status().isCreated()));
    }

    @Test
    @DisplayName("P8 carrera: convertir un producto vacío a porciones frente a una entrada por cantidad; la entrada siempre entra y la conversión solo gana si llegó primero")
    void convertVersusReceive() throws Exception {
        int converted = 0;
        for (int round = 0; round < ROUNDS; round++) {
            String name = "Queso " + round;
            long id = createProduct(productBody(name, true, false, null, null));
            List<Integer> statuses = race(
                    () -> as("admin", put(PRODUCTS + "/" + id), productBody(name, true, false, "PORTION", 32))
                            .andReturn().getResponse().getStatus(),
                    () -> receive(id, 10, null, TODAY.plusDays(30)).andReturn().getResponse().getStatus());

            assertThat(statuses.get(1)).isEqualTo(201);
            assertThat(statuses.get(0)).isIn(200, 422);
            String kind = jdbcTemplate.queryForObject("SELECT portion_kind FROM product WHERE id = ?", String.class, id);
            if (statuses.get(0) == 200) {
                converted++;
                assertThat(kind).isEqualTo("PORTION");
            } else {
                assertThat(kind).isNull();   // la entrada ganó el bloqueo: ya había historial
            }
            assertThat(lotSum(id)).isEqualTo(movementSum(id)).isEqualTo(10);
            assertNoNegativeStock();
        }
        assertThat(converted).isBetween(0, ROUNDS);
    }

    @Test
    @DisplayName("P8 carrera: cambiar la razón de un producto vacío frente a una entrada por presentaciones; el lote usa la razón con la que ganó el bloqueo")
    void changeRatioVersusReceiveByPresentations() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            String name = "Queso " + round;
            long id = portionIngredient(name, "PORTION", 32);
            List<Integer> statuses = race(
                    () -> as("admin", put(PRODUCTS + "/" + id), productBody(name, true, false, "PORTION", 25))
                            .andReturn().getResponse().getStatus(),
                    () -> receive(id, null, 2, TODAY.plusDays(30)).andReturn().getResponse().getStatus());

            assertThat(statuses.get(1)).isEqualTo(201);
            int ratio = jdbcTemplate.queryForObject("SELECT portions_per_presentation FROM product WHERE id = ?",
                    Integer.class, id);
            if (statuses.get(0) == 200) {
                assertThat(ratio).isEqualTo(25);
                assertThat(lotSum(id)).isEqualTo(50);      // la edición ganó: la entrada usa la razón nueva
            } else {
                assertThat(statuses.get(0)).isEqualTo(422);
                assertThat(ratio).isEqualTo(32);
                assertThat(lotSum(id)).isEqualTo(64);      // la entrada ganó: la razón queda bloqueada
            }
            assertThat(lotSum(id)).isEqualTo(movementSum(id));
            assertNoNegativeStock();
        }
    }

    @Test
    @DisplayName("P8 carrera: cambiar la razón de un insumo con existencias frente a una venta que lo consume; siempre 422 en la edición, venta 201 y stock coherente")
    void changeRatioVersusSale() throws Exception {
        long waiter = lauraId;
        long cheese = portionIngredient("Queso", "PORTION", 32);
        long board = createProduct(productBody("Mini tabla", false, true, null, null));
        as("admin", put(PRODUCTS + "/" + board + "/recipe"),
                Map.of("lines", List.of(Map.of("ingredientId", cheese, "quantity", 2)))).andExpect(status().isOk());
        for (int round = 0; round < ROUNDS; round++) {
            long lot = receiveOk(cheese, 2, null, TODAY.plusDays(10 + round));
            List<Integer> statuses = race(
                    () -> as("admin", put(PRODUCTS + "/" + cheese), productBody("Queso", true, false, "PORTION", 25))
                            .andReturn().getResponse().getStatus(),
                    () -> as("admin", post("/api/v1/orders"), orderBody(board, waiter)).andReturn().getResponse()
                            .getStatus());

            assertThat(statuses).containsExactly(422, 201);
            assertThat(availableOf(lot)).isZero();
            assertThat(jdbcTemplate.queryForObject("SELECT portions_per_presentation FROM product WHERE id = ?",
                    Integer.class, cheese)).isEqualTo(32);
            assertThat(lotSum(cheese)).isEqualTo(movementSum(cheese)).isZero();
            assertNoNegativeStock();
        }
    }

    // ---------- apoyo ----------

    private Map<String, Object> orderBody(long productId, long waiter) {
        Map<String, Object> body = new HashMap<>();
        body.put("tableId", table);
        body.put("waiterId", waiter);
        body.put("items", List.of(Map.of("productId", productId, "quantity", 1)));
        return body;
    }

    private void assertNoNegativeStock() {
        assertThat(count("SELECT count(*) FROM stock_lot WHERE quantity_available < 0")).isZero();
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
                results.add(future.get(30, TimeUnit.SECONDS));   // un interbloqueo agotaría este plazo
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
