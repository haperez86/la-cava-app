package co.lacava.gestion.orders.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import co.lacava.gestion.inventory.application.InventoryService;
import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Estabilización Fase 1 (S5-S8): carrera cobro-pedido, idempotencia de crear y cobrar, y cancelación simultánea,
 * con hilos reales contra PostgreSQL.
 */
class OrderConcurrencyIdempotencyIntegrationTest extends IntegrationTest {

    private static final String ORDERS = "/api/v1/orders";
    private static final String TABLES = "/api/v1/tables";
    private static final String TABS = TABLES + "/tabs";
    private static final String PAY = "/api/v1/billing/tables/%d/pay";
    private static final String KEY_HEADER = "Idempotency-Key";
    private static final String REPLAYED_HEADER = "Idempotency-Replayed";

    @Autowired
    private UserService users;

    @Autowired
    private InventoryService inventory;

    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, String> tokens = new HashMap<>();
    private long adminId;
    private long lauraId;
    private long wine;
    private long lotId;

    private record Reply(int status, String body, String replayed) {
        JsonNode tree(ObjectMapper json) {
            return json.readTree(body);
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        adminId = users.create("admin", "Administrador", "admin123", Role.ADMIN).getId();
        users.create("camila", "Camila Torres", "camila123", Role.CASHIER);
        lauraId = users.create("laura", "Laura Gómez", "laura123", Role.WAITER).getId();
        for (String username : List.of("admin", "camila", "laura")) {
            tokens.put(username, tokenOf(username));
        }
        Map<String, Object> product = new HashMap<>();
        product.put("name", "Copa de vino tinto");
        product.put("categoryId", categoryId("Carta"));
        product.put("price", 18000);
        wine = json.readTree(call("admin", post("/api/v1/products"), product, null).body()).get("id").asLong();
        lotId = inventory.receiveLot(wine, 500, LocalDate.now().plusDays(60), null, adminId).id();
        assertThat(call("admin", post("/api/v1/cash/sessions"), Map.of("openingAmount", 100000), null).status())
                .isEqualTo(201);
    }

    // ---------- (a) cobrar y crear a la vez en una cuenta de cliente ----------

    @Test
    @DisplayName("CA S6 cobrar y crear pedido simultáneos en una cuenta de cliente: nunca queda un pedido abierto sobre una cuenta cobrada")
    void s6PayAndCreateNeverLeaveOpenOrderOnClosedTab() throws Exception {
        int creates201 = 0;
        int creates409 = 0;
        for (int i = 0; i < 25; i++) {
            long tab = openTab("Cliente " + i);
            assertThat(call("camila", post(ORDERS), order(tab, 1), null).status()).isEqualTo(201);
            List<Reply> replies = race(
                    () -> call("camila", post(PAY.formatted(tab)), cashPayment(), null),
                    () -> call("camila", post(ORDERS), order(tab, 1), null));
            assertThat(replies.get(0).status()).isEqualTo(201);
            int create = replies.get(1).status();
            assertThat(create).isIn(201, 409);
            if (create == 201) {
                creates201++;
            } else {
                creates409++;
            }
            long stranded = count("""
                    SELECT count(*) FROM customer_order o JOIN dining_table t ON t.id = o.table_id
                    WHERE t.id = %d AND t.closed_at IS NOT NULL AND o.status NOT IN ('CLOSED', 'CANCELLED')
                    """.formatted(tab));
            assertThat(stranded).as("iteración %d: pedido abierto sobre cuenta cobrada", i).isZero();
        }
        assertThat(creates201 + creates409).isEqualTo(25);
    }

    // ---------- (b) dos creaciones idénticas simultáneas con la misma clave ----------

    @Test
    @DisplayName("CA S7 dos creaciones idénticas simultáneas con la misma Idempotency-Key: un pedido, mismas respuestas y stock descontado una vez")
    void s7ConcurrentCreateWithSameKeyCreatesOneOrder() throws Exception {
        long table = createTable(7);
        Map<String, Object> body = order(table, 3);
        List<Reply> replies = race(
                () -> call("admin", post(ORDERS), body, "key-create-1"),
                () -> call("admin", post(ORDERS), body, "key-create-1"),
                () -> call("admin", post(ORDERS), body, "key-create-1"));

        assertThat(replies).allSatisfy(r -> assertThat(r.status()).isEqualTo(201));
        assertThat(replies.stream().map(r -> r.tree(json).get("id").asLong()).distinct()).hasSize(1);
        assertThat(replies.stream().map(Reply::body).distinct()).hasSize(1);
        assertThat(replies.stream().filter(r -> "true".equals(r.replayed()))).hasSize(2);
        assertThat(count("SELECT count(*) FROM customer_order")).isEqualTo(1);
        assertThat(availableOf(lotId)).isEqualTo(497);
        assertThat(count("SELECT count(*) FROM stock_movement WHERE type = 'SALE'")).isEqualTo(1);
    }

    // ---------- (c) reintento tras timeout ----------

    @Test
    @DisplayName("CA S7 reintento con la misma clave tras un éxito devuelve la réplica sin pedido nuevo; con otro cuerpo → 422")
    void s7RetryReplaysAndDifferentBodyIsRejected() throws Exception {
        long table = createTable(7);
        Reply first = call("admin", post(ORDERS), order(table, 2), "key-retry");
        Reply retry = call("admin", post(ORDERS), order(table, 2), "key-retry");

        assertThat(first.status()).isEqualTo(201);
        assertThat(first.replayed()).isNull();
        assertThat(retry.status()).isEqualTo(201);
        assertThat(retry.replayed()).isEqualTo("true");
        assertThat(retry.body()).isEqualTo(first.body());
        assertThat(count("SELECT count(*) FROM customer_order")).isEqualTo(1);
        assertThat(availableOf(lotId)).isEqualTo(498);

        Reply other = call("admin", post(ORDERS), order(table, 5), "key-retry");
        assertThat(other.status()).isEqualTo(422);
        assertThat(other.tree(json).get("detail").asString())
                .isEqualTo("La clave de idempotencia ya se usó con otra solicitud.");
        assertThat(count("SELECT count(*) FROM customer_order")).isEqualTo(1);
        assertThat(availableOf(lotId)).isEqualTo(498);
    }

    @Test
    @DisplayName("CA S7 una primera petición fallida no deja la clave y el reintento se ejecuta normal")
    void s7FailedFirstRequestLeavesNoKey() throws Exception {
        long table = createTable(7);
        Reply failed = call("admin", post(ORDERS), order(table, 9999), "key-fail");
        assertThat(failed.status()).isIn(400, 422);
        assertThat(count("SELECT count(*) FROM idempotency_key")).isZero();

        Reply retry = call("admin", post(ORDERS), order(table, 1), "key-fail");
        assertThat(retry.status()).isEqualTo(201);
        assertThat(retry.replayed()).isNull();
        assertThat(count("SELECT count(*) FROM idempotency_key")).isEqualTo(1);
    }

    // ---------- (d) cobros simultáneos ----------

    @Test
    @DisplayName("CA S7 dos cobros simultáneos sin clave: uno 201 y otro 409; con la misma clave ambos 201 con la misma factura")
    void s7ConcurrentPaymentsSerialize() throws Exception {
        long table = createTable(4);
        assertThat(call("admin", post(ORDERS), order(table, 2), null).status()).isEqualTo(201);

        List<Reply> plain = race(
                () -> call("camila", post(PAY.formatted(table)), cashPayment(), null),
                () -> call("camila", post(PAY.formatted(table)), cashPayment(), null));
        assertThat(plain.stream().map(Reply::status).sorted().toList()).containsExactly(201, 409);
        assertThat(count("SELECT count(*) FROM bill")).isEqualTo(1);

        // Misma clave: la segunda petición recibe la factura ya emitida.
        assertThat(call("admin", post(ORDERS), order(table, 1), null).status()).isEqualTo(201);
        List<Reply> keyed = race(
                () -> call("camila", post(PAY.formatted(table)), cashPayment(), "key-pay"),
                () -> call("camila", post(PAY.formatted(table)), cashPayment(), "key-pay"));
        assertThat(keyed).allSatisfy(r -> assertThat(r.status()).isEqualTo(201));
        assertThat(keyed.stream().map(r -> r.tree(json).get("number").asString()).distinct()).hasSize(1);
        assertThat(keyed.stream().filter(r -> "true".equals(r.replayed()))).hasSize(1);
        assertThat(count("SELECT count(*) FROM bill")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM customer_order WHERE status = 'CLOSED'")).isEqualTo(2);
    }

    // ---------- (e) cancelación simultánea ----------

    @Test
    @DisplayName("CA S5 cancelación simultánea: uno 200 y otro 409; la devolución a lotes y su movimiento ocurren una sola vez")
    void s5ConcurrentCancelReturnsStockOnce() throws Exception {
        long table = createTable(4);
        long orderId = json.readTree(call("admin", post(ORDERS), order(table, 4), null).body()).get("id").asLong();
        assertThat(availableOf(lotId)).isEqualTo(496);

        Map<String, Object> reason = Map.of("reason", "Cliente se arrepintió");
        List<Reply> replies = race(
                () -> call("camila", post(ORDERS + "/" + orderId + "/cancel"), reason, null),
                () -> call("camila", post(ORDERS + "/" + orderId + "/cancel"), reason, null));

        assertThat(replies.stream().map(Reply::status).sorted().toList()).containsExactly(200, 409);
        assertThat(availableOf(lotId)).isEqualTo(500);
        assertThat(count("SELECT count(*) FROM stock_movement WHERE type = 'ORDER_CANCEL_RETURN'")).isEqualTo(1);
    }

    // ---------- (f) sin cabecera, igual que antes ----------

    @Test
    @DisplayName("CA S7 sin Idempotency-Key cada petición se ejecuta y no se guarda ninguna clave")
    void s7WithoutHeaderBehavesAsBefore() throws Exception {
        long table = createTable(7);
        assertThat(call("admin", post(ORDERS), order(table, 1), null).status()).isEqualTo(201);
        assertThat(call("admin", post(ORDERS), order(table, 1), null).status()).isEqualTo(201);
        assertThat(count("SELECT count(*) FROM customer_order")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM idempotency_key")).isZero();
        assertThat(availableOf(lotId)).isEqualTo(498);
    }

    // ---------- utilidades ----------

    private List<Reply> race(Callable<Reply>... tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.length);
        try {
            CountDownLatch ready = new CountDownLatch(tasks.length);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<Reply>> futures = new ArrayList<>();
            for (Callable<Reply> task : tasks) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return task.call();
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            List<Reply> replies = new ArrayList<>();
            for (Future<Reply> future : futures) {
                replies.add(future.get(30, TimeUnit.SECONDS));
            }
            return replies;
        } finally {
            pool.shutdownNow();
        }
    }

    private Map<String, Object> order(long tableId, int quantity) {
        Map<String, Object> body = new HashMap<>();
        body.put("tableId", tableId);
        body.put("waiterId", lauraId);
        body.put("items", List.of(Map.of("productId", wine, "quantity", quantity)));
        return body;
    }

    private static Map<String, Object> cashPayment() {
        return Map.of("paymentMethod", "CASH", "receivedAmount", 500000);
    }

    private long openTab(String name) throws Exception {
        Reply reply = call("camila", post(TABS), Map.of("customerName", name), null);
        assertThat(reply.status()).isEqualTo(201);
        return reply.tree(json).get("id").asLong();
    }

    private long createTable(int number) throws Exception {
        Reply reply = call("admin", post(TABLES), Map.of("number", number), null);
        assertThat(reply.status()).isEqualTo(201);
        return reply.tree(json).get("id").asLong();
    }

    private int availableOf(long lot) {
        return jdbcTemplate.queryForObject("SELECT quantity_available FROM stock_lot WHERE id = ?", Integer.class,
                lot);
    }

    private long count(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    private Reply call(String username, MockHttpServletRequestBuilder request, Object body, String key)
            throws Exception {
        request.header("Authorization", "Bearer " + tokens.get(username));
        if (key != null) {
            request.header(KEY_HEADER, key);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        MockHttpServletResponse response = mockMvc.perform(request).andReturn().getResponse();
        return new Reply(response.getStatus(), response.getContentAsString(), response.getHeader(REPLAYED_HEADER));
    }

    private String tokenOf(String username) throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", username + "123"))))
                .andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("token").asString();
    }
}
