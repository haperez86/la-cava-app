package co.lacava.gestion.cash.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import co.lacava.gestion.cash.application.CashService;
import co.lacava.gestion.inventory.application.InventoryService;
import co.lacava.gestion.notifications.application.NotificationService;
import co.lacava.gestion.orders.application.OpenAccountsSummaryProvider;
import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * S16 (corrección de la carrera): el cierre y la apertura de caja y la creación/cancelación de pedidos se serializan
 * con un bloqueo consultivo transaccional (compartido en pedidos, exclusivo en abrir y cerrar), tomado antes que el
 * turno, así que {@code closed_with_open_accounts_*} es exactamente lo que queda abierto al momento efectivo del
 * cierre, haya o no turno abierto. Hilos reales contra PostgreSQL.
 */
class CashCloseConcurrencyIntegrationTest extends IntegrationTest {

    private static final String CASH = "/api/v1/cash";
    private static final String CLOSE = CASH + "/current/close";
    private static final String COUNT = CASH + "/current/count";
    private static final String BILLING = "/api/v1/billing";

    @Autowired
    private UserService users;

    @Autowired
    private InventoryService inventory;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoSpyBean
    private NotificationService notifications;

    @MockitoSpyBean
    private OpenAccountsSummaryProvider openAccountsProvider;

    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, String> tokens = new HashMap<>();
    private final ExecutorService pool = Executors.newFixedThreadPool(6);
    private long adminId;
    private long lauraId;
    private long wine;
    private int tableSeq;

    @BeforeEach
    void setUp() throws Exception {
        adminId = users.create("admin", "Administrador", "admin123", Role.ADMIN).getId();
        users.create("camila", "Camila Torres", "camila123", Role.CASHIER);
        lauraId = users.create("laura", "Laura Gómez", "laura123", Role.WAITER).getId();
        for (String username : List.of("admin", "camila", "laura")) {
            tokens.put(username, tokenOf(username));
        }
        Map<String, Object> body = new HashMap<>();
        body.put("name", "Copa de vino tinto");
        body.put("categoryId", categoryId("Carta"));
        body.put("price", 18000);
        wine = json.readTree(as("admin", post("/api/v1/products"), body).andExpect(status().isCreated()).andReturn()
                .getResponse().getContentAsString()).get("id").asLong();
        inventory.receiveLot(wine, 5000, LocalDate.now().plusYears(3), null, adminId);
    }

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
        reset(notifications, openAccountsProvider);
    }

    // ---------- a) el cierre espera a un pedido en vuelo ----------

    @Test
    @DisplayName("S16 (a) el cierre se bloquea detrás de un pedido en vuelo; al soltarlo responde 409 con los valores nuevos (changed) y, confirmando, graba exactamente lo vivo")
    void closeWaitsForInFlightOrder() throws Exception {
        open();
        createOrder(newTable(), 1);
        save();
        CountDownLatch inTx = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean hold = new AtomicBoolean(true);
        doAnswer(invocation -> {
            if (hold.getAndSet(false)) {
                inTx.countDown();
                release.await(30, TimeUnit.SECONDS);
            }
            return invocation.callRealMethod();
        }).when(notifications).notifyOrderCreated(anyLong(), anyInt(), any());

        long table2 = newTable();
        Future<Long> creating = pool.submit(() -> createOrder(table2, 1));
        assertThat(inTx.await(10, TimeUnit.SECONDS)).isTrue();

        Future<ResultActions> closing = pool.submit(() -> as("admin", post(CLOSE), confirm(1, 18000)));
        assertThatStaysBlocked(closing);

        release.countDown();
        creating.get(30, TimeUnit.SECONDS);
        JsonNode conflict = json.readTree(closing.get(30, TimeUnit.SECONDS).andExpect(status().isConflict())
                .andReturn().getResponse().getContentAsString());
        assertThat(conflict.get("code").asString()).isEqualTo("OPEN_ACCOUNTS_CONFIRMATION_REQUIRED");
        assertThat(conflict.get("changed").asBoolean()).isTrue();
        assertThat(conflict.get("openAccounts").get("count").asInt()).isEqualTo(2);
        assertThat(conflict.get("openAccounts").get("total").asDouble()).isEqualTo(36000.0);

        as("admin", post(CLOSE), confirm(2, 36000)).andExpect(status().isOk());
        assertRecorded(2, 36000);
        assertRecordedEqualsLiveState();
    }

    // ---------- b) un pedido nuevo espera a un cierre retenido ----------

    @Test
    @DisplayName("S16 (b) con el cierre en curso, la creación de un pedido espera, termina tras el commit y no cambia lo grabado; el pedido es del siguiente turno")
    void orderWaitsForInFlightClose() throws Exception {
        open();
        createOrder(newTable(), 1);
        save();
        CountDownLatch inClose = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean hold = new AtomicBoolean(true);
        doAnswer(invocation -> {
            Object result = invocation.callRealMethod();
            if (hold.getAndSet(false)) {
                inClose.countDown();
                release.await(30, TimeUnit.SECONDS);
            }
            return result;
        }).when(openAccountsProvider).summarize();

        Future<ResultActions> closing = pool.submit(() -> as("admin", post(CLOSE), confirm(1, 18000)));
        assertThat(inClose.await(10, TimeUnit.SECONDS)).isTrue();

        long table2 = newTable();
        Future<Long> creating = pool.submit(() -> createOrder(table2, 1));
        try {
            creating.get(500, TimeUnit.MILLISECONDS);
            throw new AssertionError("La creación debía esperar al cierre");
        } catch (TimeoutException expected) {
            // espera el turno bloqueado por el cierre
        }
        assertThat(count("SELECT count(*) FROM customer_order")).isEqualTo(1);

        release.countDown();
        closing.get(30, TimeUnit.SECONDS).andExpect(status().isOk());
        long orderId = creating.get(30, TimeUnit.SECONDS);

        assertRecorded(1, 18000);
        assertRecordedEqualsLiveState();
        Timestamp closedAt = jdbcTemplate.queryForObject("SELECT closed_at FROM cash_session", Timestamp.class);
        Timestamp createdAt = jdbcTemplate.queryForObject("SELECT created_at FROM customer_order WHERE id = ?",
                Timestamp.class, orderId);
        assertThat(createdAt).isAfterOrEqualTo(closedAt);
    }

    // ---------- c) estrés ----------

    @Test
    @DisplayName("S16 (c) estrés: cierre vs creación vs cancelación vs cobro simultáneos; lo grabado es exactamente lo abierto al cierre, sin interbloqueos")
    void stressCloseVsCreateCancelPay() throws Exception {
        for (int iteration = 0; iteration < 8; iteration++) {
            open();
            long tablePay = newTable();
            long tableCancel = newTable();
            long tableKeep = newTable();
            createOrder(tablePay, 1);
            long cancelOrder = createOrder(tableCancel, 2);
            createOrder(tableKeep, 1);
            save();
            long tableNew = newTable();
            CountDownLatch start = new CountDownLatch(1);

            Future<Integer> closing = pool.submit(() -> {
                start.await();
                return closeUntilDone();
            });
            Future<Long> creating = pool.submit(() -> {
                start.await();
                return createOrder(tableNew, 1);
            });
            Future<Integer> cancelling = pool.submit(() -> {
                start.await();
                return as("admin", post("/api/v1/orders/" + cancelOrder + "/cancel"), Map.of("reason", "Estrés"))
                        .andReturn().getResponse().getStatus();
            });
            Future<Integer> paying = pool.submit(() -> {
                start.await();
                return as("camila", post(BILLING + "/tables/" + tablePay + "/pay"),
                        Map.of("paymentMethod", "CASH", "receivedAmount", 18000)).andReturn().getResponse().getStatus();
            });
            start.countDown();

            // Todo termina (sin interbloqueos) en un tiempo máximo.
            assertThat(closing.get(60, TimeUnit.SECONDS)).isEqualTo(200);
            creating.get(60, TimeUnit.SECONDS);
            assertThat(cancelling.get(60, TimeUnit.SECONDS)).isIn(200, 409);
            assertThat(paying.get(60, TimeUnit.SECONDS)).isIn(201, 409);

            assertThat(count("SELECT count(*) FROM cash_session WHERE status = 'CLOSED'")).isEqualTo(iteration + 1);
            assertRecordedEqualsLiveState();
        }
    }

    // ---------- d) cancelar vs cierre y cobrar vs cierre ----------

    @Test
    @DisplayName("S16 (d) cancelar vs cierre: un solo ganador y lo grabado coincide con lo abierto al cierre")
    void cancelVsClose() throws Exception {
        for (int i = 0; i < 6; i++) {
            open();
            long cancelOrder = createOrder(newTable(), 1);
            createOrder(newTable(), 1);
            save();
            CountDownLatch start = new CountDownLatch(1);
            Future<Integer> closing = pool.submit(() -> {
                start.await();
                return closeUntilDone();
            });
            Future<Integer> cancelling = pool.submit(() -> {
                start.await();
                return as("admin", post("/api/v1/orders/" + cancelOrder + "/cancel"), Map.of("reason", "x"))
                        .andReturn().getResponse().getStatus();
            });
            start.countDown();
            assertThat(closing.get(60, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(cancelling.get(60, TimeUnit.SECONDS)).isEqualTo(200);
            assertRecordedEqualsLiveState();
        }
    }

    @Test
    @DisplayName("S16 (d) cobrar vs cierre: o se cobra antes (y no cuenta) o el cierre gana y el cobro responde 409; nunca ambos")
    void payVsClose() throws Exception {
        for (int i = 0; i < 6; i++) {
            open();
            long payTable = newTable();
            createOrder(payTable, 1);
            createOrder(newTable(), 1);
            save();
            CountDownLatch start = new CountDownLatch(1);
            Future<Integer> closing = pool.submit(() -> {
                start.await();
                return closeUntilDone();
            });
            Future<Integer> paying = pool.submit(() -> {
                start.await();
                return as("camila", post(BILLING + "/tables/" + payTable + "/pay"),
                        Map.of("paymentMethod", "CASH", "receivedAmount", 18000)).andReturn().getResponse().getStatus();
            });
            start.countDown();
            assertThat(closing.get(60, TimeUnit.SECONDS)).isEqualTo(200);
            int payStatus = paying.get(60, TimeUnit.SECONDS);
            assertThat(payStatus).isIn(201, 409);
            assertThat(count("SELECT count(*) FROM bill")).isEqualTo(payStatus == 201 ? 1 : 0);
            assertRecordedEqualsLiveState();
            jdbcTemplate.update("DELETE FROM bill_line");
            jdbcTemplate.update("UPDATE customer_order SET bill_id = NULL");
            jdbcTemplate.update("DELETE FROM bill");
        }
    }

    // ---------- e) borde sin turno abierto: bloqueo consultivo ----------

    @Test
    @DisplayName("S16 (e) una creación de pedido en vuelo SIN turno abierto bloquea la apertura de caja hasta confirmar")
    void inFlightOrderWithoutOpenSessionBlocksOpening() throws Exception {
        CountDownLatch inTx = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        holdFirstCreation(inTx, release);
        long table = newTable();
        Future<Long> creating = pool.submit(() -> createOrder(table, wine, 1));
        assertThat(inTx.await(10, TimeUnit.SECONDS)).isTrue();

        Future<ResultActions> opening = pool.submit(
                () -> as("admin", post(CASH + "/sessions"), Map.of("openingAmount", 100000)));
        assertThatStaysBlocked(opening);
        assertThat(count("SELECT count(*) FROM cash_session")).isZero();

        release.countDown();
        creating.get(30, TimeUnit.SECONDS);
        opening.get(30, TimeUnit.SECONDS).andExpect(status().isCreated());
        assertThat(count("SELECT count(*) FROM cash_session")).isEqualTo(1);
    }

    @Test
    @DisplayName("S16 (e) con una apertura/cierre en curso (consultivo exclusivo) y sin turno abierto, la creación de pedido espera")
    void orderWaitsForOpenOrCloseInFlightWithoutOpenSession() throws Exception {
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Future<?> holder = pool.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            jdbcTemplate.query("select pg_advisory_xact_lock(?)", rs -> {
            }, CashService.ORDERS_LOCK_KEY);
            holding.countDown();
            try {
                release.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }));
        assertThat(holding.await(10, TimeUnit.SECONDS)).isTrue();

        long table = newTable();
        Future<Long> creating = pool.submit(() -> createOrder(table, wine, 1));
        try {
            creating.get(500, TimeUnit.MILLISECONDS);
            throw new AssertionError("La creación debía esperar a la apertura/cierre");
        } catch (TimeoutException expected) {
            // espera el consultivo exclusivo
        }
        assertThat(count("SELECT count(*) FROM customer_order")).isZero();

        release.countDown();
        holder.get(30, TimeUnit.SECONDS);
        creating.get(30, TimeUnit.SECONDS);
        assertThat(count("SELECT count(*) FROM customer_order")).isEqualTo(1);
    }

    @Test
    @DisplayName("S16 (e) dos creaciones simultáneas no se bloquean entre sí (consultivo compartido)")
    void twoCreationsDoNotBlockEachOther() throws Exception {
        long other = newProduct("Tabla La Cava", 58000);
        inventory.receiveLot(other, 100, LocalDate.now().plusYears(3), null, adminId);
        CountDownLatch inTx = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        holdFirstCreation(inTx, release);
        long table1 = newTable();
        long table2 = newTable();
        Future<Long> first = pool.submit(() -> createOrder(table1, wine, 1));
        assertThat(inTx.await(10, TimeUnit.SECONDS)).isTrue();

        // La primera sigue retenida dentro de su transacción: la segunda debe terminar igual.
        Future<Long> second = pool.submit(() -> createOrder(table2, other, 1));
        second.get(10, TimeUnit.SECONDS);
        assertThat(first.isDone()).isFalse();

        release.countDown();
        first.get(30, TimeUnit.SECONDS);
        assertThat(count("SELECT count(*) FROM customer_order")).isEqualTo(2);
    }

    // ---------- helpers ----------

    private void holdFirstCreation(CountDownLatch inTx, CountDownLatch release) {
        AtomicBoolean hold = new AtomicBoolean(true);
        doAnswer(invocation -> {
            if (hold.getAndSet(false)) {
                inTx.countDown();
                release.await(30, TimeUnit.SECONDS);
            }
            return invocation.callRealMethod();
        }).when(notifications).notifyOrderCreated(anyLong(), anyInt(), any());
    }

    private long newProduct(String name, int price) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("categoryId", categoryId("Carta"));
        body.put("price", price);
        return json.readTree(as("admin", post("/api/v1/products"), body).andExpect(status().isCreated()).andReturn()
                .getResponse().getContentAsString()).get("id").asLong();
    }

    private long createOrder(long tableId, long productId, int quantity) throws Exception {
        Map<String, Object> item = new HashMap<>();
        item.put("productId", productId);
        item.put("quantity", quantity);
        Map<String, Object> body = new HashMap<>();
        body.put("tableId", tableId);
        body.put("waiterId", lauraId);
        body.put("items", List.of(item));
        String response = as("camila", post("/api/v1/orders"), body).andExpect(status().isCreated()).andReturn()
                .getResponse().getContentAsString();
        return json.readTree(response).get("id").asLong();
    }

    private void assertThatStaysBlocked(Future<?> future) throws Exception {
        try {
            future.get(500, TimeUnit.MILLISECONDS);
            throw new AssertionError("Debía quedar bloqueado");
        } catch (TimeoutException expected) {
            // bloqueado, como se espera
        }
    }

    /** Cierra reintentando con la confirmación vigente hasta que el cierre responde algo distinto de 409. */
    private int closeUntilDone() throws Exception {
        for (int attempt = 0; attempt < 20; attempt++) {
            JsonNode current = json.readTree(as("admin", get(CASH + "/current"), null).andReturn().getResponse()
                    .getContentAsString());
            JsonNode open = current.get("openAccounts");
            Object body = open.get("count").asInt() == 0 ? null
                    : confirm(open.get("count").asInt(), open.get("total").asDouble());
            ResultActions result = as("admin", post(CLOSE), body);
            int code = result.andReturn().getResponse().getStatus();
            if (code != 409) {
                return code;
            }
            // 409 por confirmación desfasada o conteo desactualizado: se reconfirma y se reintenta.
            String text = result.andReturn().getResponse().getContentAsString();
            if (text.contains("COUNT_STALE")) {
                save();
            }
        }
        throw new AssertionError("El cierre no terminó");
    }

    /** Lo grabado en el último turno cerrado == cuentas abiertas al instante del cierre, calculadas desde las tablas. */
    private void assertRecordedEqualsLiveState() {
        Map<String, Object> session = jdbcTemplate.queryForMap("""
                SELECT id, closed_at, closed_with_open_accounts_count AS c, closed_with_open_accounts_total AS t
                  FROM cash_session WHERE status = 'CLOSED' ORDER BY id DESC LIMIT 1
                """);
        Timestamp closedAt = (Timestamp) session.get("closed_at");
        Map<String, Object> live = jdbcTemplate.queryForMap("""
                SELECT count(DISTINCT o.table_id) AS c,
                       COALESCE(SUM((SELECT SUM(i.unit_price * i.quantity) FROM order_item i WHERE i.order_id = o.id)), 0) AS t
                  FROM customer_order o
                 WHERE o.created_at < ?
                   AND (o.cancelled_at IS NULL OR o.cancelled_at > ?)
                   AND (o.closed_at IS NULL OR o.closed_at > ?)
                """, closedAt, closedAt, closedAt);
        long liveCount = ((Number) live.get("c")).longValue();
        BigDecimal liveTotal = (BigDecimal) live.get("t");
        if (liveCount == 0) {
            assertThat(session.get("c")).isNull();
            assertThat(session.get("t")).isNull();
        } else {
            assertThat(((Number) session.get("c")).longValue()).isEqualTo(liveCount);
            assertThat((BigDecimal) session.get("t")).isEqualByComparingTo(liveTotal);
            assertThat(liveTotal.signum()).isPositive();
        }
    }

    private void assertRecorded(int count, int total) {
        Map<String, Object> row = jdbcTemplate.queryForMap("""
                SELECT closed_with_open_accounts_count AS c, closed_with_open_accounts_total AS t
                  FROM cash_session WHERE status = 'CLOSED' ORDER BY id DESC LIMIT 1
                """);
        assertThat(((Number) row.get("c")).intValue()).isEqualTo(count);
        assertThat((BigDecimal) row.get("t")).isEqualByComparingTo(BigDecimal.valueOf(total));
    }

    private static Map<String, Object> confirm(int count, double total) {
        return Map.of("confirmOpenAccounts", Map.of("count", count, "total", total));
    }

    private void open() throws Exception {
        as("admin", post(CASH + "/sessions"), Map.of("openingAmount", 100000)).andExpect(status().isCreated());
    }

    private void save() throws Exception {
        as("admin", put(COUNT), Map.of("counts", List.of(Map.of("denomination", 100000, "quantity", 1))))
                .andExpect(status().isOk());
    }

    private long newTable() throws Exception {
        String body = as("admin", post("/api/v1/tables"), Map.of("number", ++tableSeq))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asLong();
    }

    private long createOrder(long tableId, int quantity) throws Exception {
        return createOrder(tableId, wine, quantity);
    }

    private long count(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    private ResultActions as(String username, MockHttpServletRequestBuilder request, Object body) throws Exception {
        request.header("Authorization", "Bearer " + tokens.get(username));
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mockMvc.perform(request);
    }

    private String tokenOf(String username) throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", username + "123"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("token").asString();
    }
}
