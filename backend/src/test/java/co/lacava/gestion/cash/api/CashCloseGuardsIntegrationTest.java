package co.lacava.gestion.cash.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import co.lacava.gestion.cash.application.CashService;
import co.lacava.gestion.inventory.application.InventoryService;
import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.ObjectMapper;

/**
 * Fase 3 (S16): el cierre detecta movimientos posteriores al conteo (COUNT_STALE), exige confirmar las cuentas abiertas
 * y las deja intactas, y las observaciones del arqueo se guardan y se conservan.
 */
class CashCloseGuardsIntegrationTest extends IntegrationTest {

    private static final String CASH = "/api/v1/cash";
    private static final String CURRENT = CASH + "/current";
    private static final String COUNT = CURRENT + "/count";
    private static final String CLOSE = CURRENT + "/close";
    private static final String BILLING = "/api/v1/billing";

    @Autowired
    private UserService users;

    @Autowired
    private InventoryService inventory;

    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, String> tokens = new HashMap<>();
    private long adminId;
    private long lauraId;
    private long wine;

    @BeforeEach
    void setUp() throws Exception {
        adminId = users.create("admin", "Administrador", "admin123", Role.ADMIN).getId();
        users.create("camila", "Camila Torres", "camila123", Role.CASHIER);
        lauraId = users.create("laura", "Laura Gómez", "laura123", Role.WAITER).getId();
        for (String username : List.of("admin", "camila", "laura")) {
            tokens.put(username, tokenOf(username));
        }
        wine = product("Copa de vino tinto", 18000);
        inventory.receiveLot(wine, 500, LocalDate.now().plusYears(3), null, adminId);
    }

    // ---------- cuentas abiertas ----------

    @Test
    @DisplayName("S16.5 cerrar con cuentas abiertas sin confirmar: 409 OPEN_ACCOUNTS_CONFIRMATION_REQUIRED con cantidad y total; el turno sigue abierto")
    void closeWithOpenAccountsRequiresConfirmation() throws Exception {
        open(100000);
        createOrder(createTable(1), 2);
        createOrder(createTable(2), 1);
        saveCount(Map.of());

        as("admin", get(CURRENT), null)
                .andExpect(jsonPath("$.openAccounts.count").value(2))
                .andExpect(jsonPath("$.openAccounts.total").value(54000.0));
        as("admin", post(CLOSE), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OPEN_ACCOUNTS_CONFIRMATION_REQUIRED"))
                .andExpect(jsonPath("$.openAccounts.count").value(2))
                .andExpect(jsonPath("$.openAccounts.total").value(54000.0));
        assertThat(count("SELECT count(*) FROM cash_session WHERE status = 'OPEN'")).isEqualTo(1);
    }

    @Test
    @DisplayName("S16.6 confirmar con cuentas abiertas cierra la caja sin cobrar ni tocar cuentas, pedidos ni facturas; guarda cantidad y total")
    void confirmedCloseLeavesAccountsUntouched() throws Exception {
        open(100000);
        long table1 = createTable(1);
        long order1 = createOrder(table1, 2);
        createOrder(createTable(2), 1);
        saveCount(Map.of());
        List<Map<String, Object>> ordersBefore = jdbcTemplate.queryForList(
                "SELECT id, status, closed_at, bill_id, version FROM customer_order ORDER BY id");
        List<Map<String, Object>> itemsBefore = jdbcTemplate.queryForList("SELECT * FROM order_item ORDER BY id");

        as("admin", post(CLOSE), Map.of("confirmOpenAccounts", Map.of("count", 2, "total", 54000)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.closedWithOpenAccounts.count").value(2))
                .andExpect(jsonPath("$.closedWithOpenAccounts.total").value(54000.0));

        assertThat(jdbcTemplate.queryForList("SELECT id, status, closed_at, bill_id, version FROM customer_order ORDER BY id"))
                .isEqualTo(ordersBefore);
        assertThat(jdbcTemplate.queryForList("SELECT * FROM order_item ORDER BY id")).isEqualTo(itemsBefore);
        assertThat(count("SELECT count(*) FROM bill")).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM customer_order WHERE id = ?", String.class, order1))
                .isEqualTo("PENDING");
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT closed_with_open_accounts_count AS c, closed_with_open_accounts_total AS t FROM cash_session");
        assertThat(row.get("c")).isEqualTo(2);
        assertThat(((java.math.BigDecimal) row.get("t")).intValue()).isEqualTo(54000);
    }

    @Test
    @DisplayName("S16.5 si las cuentas abiertas cambian entre la advertencia y la confirmación: 409 con los valores actuales y no cierra")
    void outdatedConfirmationIsRejected() throws Exception {
        open(100000);
        createOrder(createTable(1), 2);
        saveCount(Map.of());
        long table2 = createTable(2);
        createOrder(table2, 1);

        as("admin", post(CLOSE), Map.of("confirmOpenAccounts", Map.of("count", 1, "total", 36000)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OPEN_ACCOUNTS_CONFIRMATION_REQUIRED"))
                .andExpect(jsonPath("$.changed").value(true))
                .andExpect(jsonPath("$.openAccounts.count").value(2))
                .andExpect(jsonPath("$.openAccounts.total").value(54000.0));
        assertThat(count("SELECT count(*) FROM cash_session WHERE status = 'OPEN'")).isEqualTo(1);

        as("admin", post(CLOSE), Map.of("confirmOpenAccounts", Map.of("count", 2, "total", 54000)))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("S16 sin cuentas abiertas el cuerpo no es necesario y no se guarda nada de cuentas abiertas")
    void closeWithoutOpenAccountsNeedsNoBody() throws Exception {
        open(100000);
        saveCount(Map.of());
        as("admin", get(CURRENT), null).andExpect(jsonPath("$.openAccounts.count").value(0));
        as("admin", post(CLOSE), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.closedWithOpenAccounts").value(nullValue()));
        assertThat(count("SELECT count(*) FROM cash_session WHERE closed_with_open_accounts_count IS NOT NULL"))
                .isZero();
    }

    @Test
    @DisplayName("S16.5 confirmOpenAccounts sin total: 400 de validación (no 500) y el turno sigue abierto")
    void confirmationWithoutTotalIsRejected() throws Exception {
        open(100000);
        saveCount(Map.of());
        as("admin", post(CLOSE), Map.of("confirmOpenAccounts", Map.of("count", 1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("confirmOpenAccounts.total"));
        assertThat(count("SELECT count(*) FROM cash_session WHERE status = 'OPEN'")).isEqualTo(1);
    }

    @Test
    @DisplayName("S16.5 confirmOpenAccounts con count negativo: 400 de validación y el turno sigue abierto")
    void confirmationWithNegativeCountIsRejected() throws Exception {
        open(100000);
        saveCount(Map.of());
        as("admin", post(CLOSE), Map.of("confirmOpenAccounts", Map.of("count", -1, "total", 0)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("confirmOpenAccounts.count"));
        assertThat(count("SELECT count(*) FROM cash_session WHERE status = 'OPEN'")).isEqualTo(1);
    }

    @Test
    @DisplayName("S16.5 confirmOpenAccounts con total de 3 decimales: 400 de validación y el turno sigue abierto")
    void confirmationWithThreeDecimalsIsRejected() throws Exception {
        open(100000);
        saveCount(Map.of());
        as("admin", post(CLOSE), Map.of("confirmOpenAccounts", Map.of("count", 0, "total", 1.234)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("confirmOpenAccounts.total"));
        assertThat(count("SELECT count(*) FROM cash_session WHERE status = 'OPEN'")).isEqualTo(1);
    }

    @Test
    @DisplayName("S16.5 un cuerpo sin confirmOpenAccounts ({}) sigue cerrando como antes")
    void emptyBodyStillCloses() throws Exception {
        open(100000);
        saveCount(Map.of());
        as("admin", post(CLOSE), Map.of()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED"));
    }

    // ---------- conteo desactualizado ----------

    @Test
    @DisplayName("S16.4 un movimiento IN o OUT posterior al conteo marca countStale y el cierre responde 409 COUNT_STALE; re-guardar el conteo permite cerrar")
    void movementAfterCountMakesCountStale() throws Exception {
        open(100000);
        saveCount(Map.of());
        as("admin", get(CURRENT), null).andExpect(jsonPath("$.countStale").value(false));

        move("IN", 5000);
        as("admin", get(CURRENT), null)
                .andExpect(jsonPath("$.countStale").value(true))
                .andExpect(jsonPath("$.staleChanges[0].key").value("CASH_IN"));
        as("admin", post(CLOSE), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COUNT_STALE"))
                .andExpect(jsonPath("$.changes[0].before").value(0.0))
                .andExpect(jsonPath("$.changes[0].now").value(5000.0));
        assertThat(count("SELECT count(*) FROM cash_session WHERE status = 'OPEN'")).isEqualTo(1);

        saveCount(Map.of());
        as("admin", get(CURRENT), null).andExpect(jsonPath("$.countStale").value(false));
        move("OUT", 2000);
        as("admin", get(CURRENT), null).andExpect(jsonPath("$.countStale").value(true));
        as("admin", post(CLOSE), null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COUNT_STALE"));

        saveCount(Map.of());
        as("admin", post(CLOSE), null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED"));
    }

    @Test
    @DisplayName("S16.4 un cobro en efectivo posterior al conteo desactualiza el conteo")
    void cashPaymentAfterCountMakesCountStale() throws Exception {
        open(100000);
        long table = createTable(1);
        createOrder(table, 1);
        saveCount(Map.of());

        as("camila", post(pay(table)), Map.of("paymentMethod", "CASH", "receivedAmount", 18000)).andExpect(status().isCreated());

        as("admin", get(CURRENT), null)
                .andExpect(jsonPath("$.countStale").value(true))
                .andExpect(jsonPath("$.staleChanges[0].key").value("CASH_SALES"));
        as("admin", post(CLOSE), null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COUNT_STALE"));
        saveCount(Map.of());
        as("admin", post(CLOSE), null).andExpect(status().isOk());
    }

    @Test
    @DisplayName("S16.4 un cobro digital posterior al conteo (Nequi, Daviplata, transferencia, datáfono) desactualiza el conteo y no cambia el efectivo esperado")
    void digitalPaymentAfterCountMakesCountStaleWithoutChangingExpectedCash() throws Exception {
        open(100000);
        Map<String, Map<String, Object>> payments = new java.util.LinkedHashMap<>();
        payments.put("NEQUI", Map.of("paymentMethod", "NEQUI", "transferReference", "N-1"));
        payments.put("DAVIPLATA", Map.of("paymentMethod", "DAVIPLATA", "transferReference", "D-1"));
        payments.put("TRANSFER", Map.of("paymentMethod", "TRANSFER", "transferReference", "T-1"));
        payments.put("CARD", Map.of("paymentMethod", "CARD", "approvalCode", "AP-1"));
        int n = 0;
        for (Map.Entry<String, Map<String, Object>> payment : payments.entrySet()) {
            long table = createTable(++n);
            createOrder(table, 1);
            saveCount(Map.of());
            as("admin", get(CURRENT), null).andExpect(jsonPath("$.countStale").value(false));

            as("camila", post(pay(table)), payment.getValue()).andExpect(status().isCreated());

            as("admin", get(CURRENT), null)
                    .andExpect(jsonPath("$.countStale").value(true))
                    .andExpect(jsonPath("$.staleChanges[0].key").value(payment.getKey()))
                    .andExpect(jsonPath("$.expectedCash").value(100000.0));
            as("admin", post(CLOSE), null).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("COUNT_STALE"))
                    .andExpect(jsonPath("$.changes[0].now").value(18000.0));
        }
        saveCount(Map.of("nequiReported", 18000, "daviplataReported", 18000, "transferReported", 18000,
                "cardReported", 18000));
        as("admin", post(CLOSE), null).andExpect(status().isOk()).andExpect(jsonPath("$.expectedCash").value(100000.0));
    }

    @Test
    @DisplayName("S16.4 un turno abierto con conteo guardado antes de V16 (sin instantánea) exige reconfirmar el conteo")
    void countWithoutSnapshotIsStale() throws Exception {
        open(100000);
        saveCount(Map.of());
        jdbcTemplate.update("UPDATE cash_session SET count_saved_at = NULL, count_cash_sales = NULL, "
                + "count_cash_in = NULL, count_cash_out = NULL, count_expected_cash = NULL");
        jdbcTemplate.update("DELETE FROM cash_count_snapshot");

        as("admin", get(CURRENT), null).andExpect(jsonPath("$.countStale").value(true));
        as("admin", post(CLOSE), null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COUNT_STALE"));
        saveCount(Map.of());
        as("admin", post(CLOSE), null).andExpect(status().isOk());
    }

    // ---------- observaciones ----------

    @Test
    @DisplayName("S16.2 las observaciones del arqueo se guardan recortadas, se devuelven y se conservan al cerrar; más de 500 es 400")
    void observationsAreSavedReturnedAndKept() throws Exception {
        open(100000);
        saveCount(Map.of("observations", "  Faltó una moneda de 500  "));
        as("admin", get(CURRENT), null).andExpect(jsonPath("$.observations").value("Faltó una moneda de 500"));

        Map<String, Object> tooLong = new HashMap<>();
        tooLong.put("counts", List.of());
        tooLong.put("observations", "x".repeat(501));
        as("admin", put(COUNT), tooLong).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("observations"))
                .andExpect(jsonPath("$.errors[0].message").value("Las observaciones admiten máximo 500 caracteres."));
        as("admin", get(CURRENT), null).andExpect(jsonPath("$.observations").value("Faltó una moneda de 500"));

        as("admin", post(CLOSE), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.observations").value("Faltó una moneda de 500"));
        assertThat(jdbcTemplate.queryForObject("SELECT observations FROM cash_session", String.class))
                .isEqualTo("Faltó una moneda de 500");

        Map<String, Object> exact = new HashMap<>();
        exact.put("counts", List.of());
        exact.put("observations", "y".repeat(500));
        open(1000);
        as("admin", put(COUNT), exact).andExpect(status().isOk());
    }

    @Test
    @DisplayName("S16.2 sin observaciones (vacías o ausentes) quedan en null")
    void blankObservationsAreNull() throws Exception {
        open(100000);
        saveCount(Map.of("observations", "   "));
        as("admin", get(CURRENT), null).andExpect(jsonPath("$.observations").value(nullValue()));
    }

    // ---------- cierres duplicados y concurrentes ----------

    @Test
    @DisplayName("S16.10 un segundo cierre responde 409 y cobrar con el turno cerrado responde 409")
    void duplicateCloseAndPaymentAfterCloseAreConflicts() throws Exception {
        open(100000);
        long table = createTable(1);
        saveCount(Map.of());
        as("admin", post(CLOSE), null).andExpect(status().isOk());
        as("admin", post(CLOSE), null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(CashService.NO_OPEN));
        createOrderRaw(table);
        as("camila", post(pay(table)), Map.of("paymentMethod", "CASH", "receivedAmount", 99999))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value(CashService.NO_OPEN));
        assertThat(count("SELECT count(*) FROM bill")).isZero();
    }

    @Test
    @DisplayName("S16.10 dos cierres simultáneos: uno 200 y otro 409, un solo cierre")
    void concurrentClosesOnlyOneWins() throws Exception {
        open(100000);
        saveCount(Map.of());
        List<Integer> statuses = race(
                () -> as("admin", post(CLOSE), null).andReturn().getResponse().getStatus(),
                () -> as("admin", post(CLOSE), null).andReturn().getResponse().getStatus());
        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        assertThat(count("SELECT count(*) FROM cash_session WHERE status = 'CLOSED'")).isEqualTo(1);
    }

    @Test
    @DisplayName("S16.10 cierre y cobro simultáneos: resultado consistente, un solo cierre y la factura queda en el turno que cerró o no existe")
    void concurrentCloseAndPaymentAreConsistent() throws Exception {
        open(100000);
        long table = createTable(1);
        createOrder(table, 1);
        saveCount(Map.of());
        Map<String, Object> confirm = Map.of("confirmOpenAccounts", Map.of("count", 1, "total", 18000));

        List<Integer> statuses = race(
                () -> as("admin", post(CLOSE), confirm).andReturn().getResponse().getStatus(),
                () -> as("camila", post(pay(table)), Map.of("paymentMethod", "CASH", "receivedAmount", 18000))
                        .andReturn().getResponse().getStatus());

        assertThat(count("SELECT count(*) FROM cash_session WHERE status = 'CLOSED'")).isLessThanOrEqualTo(1);
        long bills = count("SELECT count(*) FROM bill");
        long closed = count("SELECT count(*) FROM cash_session WHERE status = 'CLOSED'");
        if (statuses.get(0) == 200 && statuses.get(1) == 201) {
            // El cobro entró primero: el cierre con la confirmación vieja o con conteo desactualizado debió fallar,
            // salvo que el cierre ganara y el cobro cayera con 409. Ambos 2xx son imposibles.
            throw new AssertionError("Cierre y cobro no pueden ganar los dos: " + statuses);
        }
        if (statuses.get(0) == 200) {
            assertThat(statuses.get(1)).isEqualTo(409);
            assertThat(bills).isZero();
            assertThat(closed).isEqualTo(1);
        } else {
            assertThat(statuses.get(0)).isEqualTo(409);
            assertThat(statuses.get(1)).isEqualTo(201);
            assertThat(bills).isEqualTo(1);
            assertThat(closed).isZero();
        }
    }

    // ---------- helpers ----------

    private List<Integer> race(java.util.concurrent.Callable<Integer> first, java.util.concurrent.Callable<Integer> second)
            throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (java.util.concurrent.Callable<Integer> task : List.of(first, second)) {
                results.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get(30, TimeUnit.SECONDS));
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    private static String pay(long tableId) {
        return BILLING + "/tables/" + tableId + "/pay";
    }

    private void open(long amount) throws Exception {
        as("admin", post(CASH + "/sessions"), Map.of("openingAmount", amount)).andExpect(status().isCreated());
    }


    private void move(String type, long amount) throws Exception {
        as("admin", post(CURRENT + "/movements"), Map.of("type", type, "amount", amount, "reason", "x"))
                .andExpect(status().isCreated());
    }

    private void saveCount(Map<String, Object> extra) throws Exception {
        Map<String, Object> body = new HashMap<>(extra);
        body.put("counts", List.of(Map.of("denomination", 100000, "quantity", 1)));
        as("admin", put(COUNT), body).andExpect(status().isOk());
    }

    private long createTable(int number) throws Exception {
        String body = as("admin", post("/api/v1/tables"), Map.of("number", number))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asLong();
    }

    private long product(String name, int price) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("categoryId", categoryId("Carta"));
        body.put("price", price);
        String response = as("admin", post("/api/v1/products"), body).andExpect(status().isCreated()).andReturn()
                .getResponse().getContentAsString();
        return json.readTree(response).get("id").asLong();
    }

    private long createOrder(long tableId, int quantity) throws Exception {
        Map<String, Object> item = new HashMap<>();
        item.put("productId", wine);
        item.put("quantity", quantity);
        Map<String, Object> body = new HashMap<>();
        body.put("tableId", tableId);
        body.put("waiterId", lauraId);
        body.put("items", List.of(item));
        String response = as("camila", post("/api/v1/orders"), body).andExpect(status().isCreated()).andReturn()
                .getResponse().getContentAsString();
        return json.readTree(response).get("id").asLong();
    }

    /** Pedido abierto para poder intentar el cobro con el turno cerrado. */
    private void createOrderRaw(long tableId) throws Exception {
        createOrder(tableId, 1);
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
