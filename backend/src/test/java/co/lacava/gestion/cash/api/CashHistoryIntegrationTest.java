package co.lacava.gestion.cash.api;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.ObjectMapper;

/** Fase 3 (S16.1-S16.3): historial de turnos y de movimientos de caja, solo lectura y solo Administrador. */
class CashHistoryIntegrationTest extends IntegrationTest {

    private static final String CASH = "/api/v1/cash";
    private static final String SESSIONS = CASH + "/sessions";
    private static final String HISTORY = CASH + "/history";

    @Autowired
    private UserService users;

    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, String> tokens = new HashMap<>();
    private long adminId;
    private long tableId;
    private int billSeq;

    @BeforeEach
    void setUp() throws Exception {
        adminId = users.create("admin", "Administrador", "admin123", Role.ADMIN).getId();
        users.create("camila", "Camila Torres", "camila123", Role.CASHIER);
        users.create("laura", "Laura Gómez", "laura123", Role.WAITER);
        for (String username : List.of("admin", "camila", "laura")) {
            tokens.put(username, tokenOf(username));
        }
        tableId = jdbcTemplate.queryForObject("""
                INSERT INTO dining_table (number, qr_token, pin, active, token_rotated_at, created_at)
                VALUES (7, 'qr-7', '1234', true, now(), now()) RETURNING id
                """, Long.class);
    }

    @Test
    @DisplayName("S16.3 GET /cash/sessions responde 200 (antes 405): más reciente primero, paginado y con resumen por turno")
    void listsSessionsNewestFirstPaginated() throws Exception {
        long s1 = closedSession("2026-11-01T15:00:00Z", 100000, 130000, 129000, "Faltó un billete", null, null);
        long s2 = closedSession("2026-11-02T15:00:00Z", 50000, 50000, 50000, null, 2, "75000.00");
        long s3 = closedSession("2026-11-03T15:00:00Z", 20000, 20000, 20000, null, null, null);
        bill(s1, "CASH", 30000, false);
        bill(s1, "NEQUI", 10000, false);
        bill(s1, "TRANSFER", 40000, true);

        as("admin", get(SESSIONS + "?page=0&size=2"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content[0].id").value(s3))
                .andExpect(jsonPath("$.content[1].id").value(s2))
                .andExpect(jsonPath("$.content[1].closedWithOpenAccounts.count").value(2))
                .andExpect(jsonPath("$.content[1].closedWithOpenAccounts.total").value(75000.0));
        as("admin", get(SESSIONS + "?page=1&size=2"), null)
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id").value(s1))
                .andExpect(jsonPath("$.content[0].status").value("CLOSED"))
                .andExpect(jsonPath("$.content[0].openedByName").value("Administrador"))
                .andExpect(jsonPath("$.content[0].closedByName").value("Administrador"))
                .andExpect(jsonPath("$.content[0].openingAmount").value(100000.0))
                .andExpect(jsonPath("$.content[0].expectedCash").value(130000.0))
                .andExpect(jsonPath("$.content[0].countedCash").value(129000.0))
                .andExpect(jsonPath("$.content[0].difference").value(-1000.0))
                .andExpect(jsonPath("$.content[0].result").value("SHORT"))
                .andExpect(jsonPath("$.content[0].observations").value("Faltó un billete"))
                .andExpect(jsonPath("$.content[0].totalsByMethod", hasSize(3)))
                .andExpect(jsonPath("$.content[0].totalsByMethod[?(@.paymentMethod=='CASH')].total").value(30000.0))
                .andExpect(jsonPath("$.content[0].totalsByMethod[?(@.paymentMethod=='NEQUI')].label").value("Nequi"))
                .andExpect(jsonPath("$.content[0].totalsByMethod[?(@.legacy==true)].label")
                        .value("Transferencia sin especificar"));
        // size se limita a 100.
        as("admin", get(SESSIONS + "?size=500"), null)
                .andExpect(jsonPath("$.size").value(100));
    }

    @Test
    @DisplayName("S16.3 los filtros status y from/to (hora de Bogotá) acotan el historial; from > to es 400")
    void filtersByStatusAndDates() throws Exception {
        closedSession("2026-11-01T15:00:00Z", 1000, 1000, 1000, null, null, null);
        // 2026-11-03 04:30Z = 2026-11-02 23:30 en Bogotá.
        long lateNight = closedSession("2026-11-03T04:30:00Z", 1000, 1000, 1000, null, null, null);
        closedSession("2026-11-03T15:00:00Z", 1000, 1000, 1000, null, null, null);
        as("admin", post(SESSIONS), Map.of("openingAmount", 5000)).andExpect(status().isCreated());

        as("admin", get(SESSIONS + "?status=OPEN"), null)
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].status").value("OPEN"))
                .andExpect(jsonPath("$.content[0].expectedCash").value(5000.0))
                .andExpect(jsonPath("$.content[0].closedAt").value(nullValue()));
        as("admin", get(SESSIONS + "?status=CLOSED"), null).andExpect(jsonPath("$.totalElements").value(3));
        as("admin", get(SESSIONS + "?status=CLOSED&from=2026-11-02&to=2026-11-02"), null)
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(lateNight));
        as("admin", get(SESSIONS + "?status=CLOSED&from=2026-11-03"), null)
                .andExpect(jsonPath("$.totalElements").value(1));
        as("admin", get(SESSIONS + "?status=CLOSED&to=2026-11-01"), null)
                .andExpect(jsonPath("$.totalElements").value(1));
        as("admin", get(SESSIONS + "?from=2026-11-05&to=2026-11-01"), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("from"));
        as("admin", get(SESSIONS + "?status=OTHER"), null).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("S16.3 el historial es solo para el Administrador: Cajero y Mesero reciben 403")
    void historyIsAdminOnly() throws Exception {
        long s1 = closedSession("2026-11-01T15:00:00Z", 1000, 1000, 1000, null, null, null);
        for (String user : List.of("camila", "laura")) {
            as(user, get(SESSIONS), null).andExpect(status().isForbidden());
            as(user, get(SESSIONS + "/" + s1), null).andExpect(status().isForbidden());
            as(user, get(HISTORY), null).andExpect(status().isForbidden());
        }
        mockMvc.perform(get(SESSIONS)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("S16.3 un turno histórico con las columnas nuevas en NULL se lee sin error")
    void historicalSessionWithNullColumnsReadsFine() throws Exception {
        long old = closedSession("2026-03-01T15:00:00Z", 50000, 60000, 59000, null, null, null);
        jdbcTemplate.update("""
                UPDATE cash_session SET observations = NULL, count_saved_at = NULL, count_cash_sales = NULL,
                       count_cash_in = NULL, count_cash_out = NULL, count_expected_cash = NULL,
                       closed_with_open_accounts_count = NULL, closed_with_open_accounts_total = NULL
                 WHERE id = ?
                """, old);
        as("admin", get(SESSIONS), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(old))
                .andExpect(jsonPath("$.content[0].observations").value(nullValue()))
                .andExpect(jsonPath("$.content[0].closedWithOpenAccounts").value(nullValue()))
                .andExpect(jsonPath("$.content[0].totalsByMethod", hasSize(0)));
        as("admin", get(SESSIONS + "/" + old), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.session.observations").value(nullValue()))
                .andExpect(jsonPath("$.session.closedWithOpenAccounts").value(nullValue()))
                .andExpect(jsonPath("$.session.countStale").value(false))
                .andExpect(jsonPath("$.session.openAccounts").value(nullValue()));
    }

    @Test
    @DisplayName("S16.3 un turno ABIERTO sin conteo guardado es pendiente (contado, diferencia y resultado nulos, nunca 0 ni Faltante); con conteo guardado muestra los reales")
    void openSessionWithoutSavedCountIsPending() throws Exception {
        as("admin", post(SESSIONS), Map.of("openingAmount", 200000)).andExpect(status().isCreated());
        long open = jdbcTemplate.queryForObject("SELECT max(id) FROM cash_session", Long.class);
        // Filas de conteo en cero sin conteo guardado (count_saved_at nulo) tampoco cuentan como conteo.
        jdbcTemplate.update("INSERT INTO cash_count (cash_session_id, denomination, quantity) VALUES (?, 50000, 0)", open);

        as("admin", get(SESSIONS + "?status=OPEN"), null)
                .andExpect(jsonPath("$.content[0].expectedCash").value(200000.0))
                .andExpect(jsonPath("$.content[0].countedCash").value(nullValue()))
                .andExpect(jsonPath("$.content[0].difference").value(nullValue()))
                .andExpect(jsonPath("$.content[0].result").value(nullValue()));
        as("admin", get(SESSIONS + "/" + open), null)
                .andExpect(jsonPath("$.session.countedCash").value(nullValue()))
                .andExpect(jsonPath("$.session.difference").value(nullValue()))
                .andExpect(jsonPath("$.session.result").value(nullValue()));

        as("admin", put(CASH + "/current/count"),
                Map.of("counts", List.of(Map.of("denomination", 100000, "quantity", 1))))
                .andExpect(status().isOk());
        as("admin", get(SESSIONS + "?status=OPEN"), null)
                .andExpect(jsonPath("$.content[0].countedCash").value(100000.0))
                .andExpect(jsonPath("$.content[0].difference").value(-100000.0))
                .andExpect(jsonPath("$.content[0].result").value("SHORT"));
        as("admin", get(SESSIONS + "/" + open), null)
                .andExpect(jsonPath("$.session.countedCash").value(100000.0))
                .andExpect(jsonPath("$.session.result").value("SHORT"));
    }

    @Test
    @DisplayName("S16.3 GET /cash/sessions/{id} da movimientos, conteo por denominación, conciliación por balde con rótulos y totales por medio; 404 si no existe")
    void sessionDetail() throws Exception {
        long s1 = closedSession("2026-11-01T15:00:00Z", 100000, 135000, 135000, "ok", null, null);
        movement(s1, "IN", 5000, "Cambio", "2026-11-01T16:00:00Z");
        movement(s1, "OUT", 2000, "Hielo", "2026-11-01T17:00:00Z");
        jdbcTemplate.update("INSERT INTO cash_count (cash_session_id, denomination, quantity) VALUES (?, 50000, 2), "
                + "(?, 20000, 1), (?, 5000, 3)", s1, s1, s1);
        bill(s1, "CASH", 30000, false);
        bill(s1, "NEQUI", 10000, false);
        bill(s1, "TRANSFER", 40000, true);
        bill(s1, "TRANSFER", 15000, false);
        jdbcTemplate.update("INSERT INTO cash_reconciliation (cash_session_id, payment_method, legacy, expected, "
                + "reported, difference, bills_count) VALUES (?, 'NEQUI', false, 10000, 9000, -1000, 1), "
                + "(?, 'TRANSFER', true, 40000, 40000, 0, 1), (?, 'TRANSFER', false, 15000, 15000, 0, 1)", s1, s1, s1);

        as("admin", get(SESSIONS + "/" + s1), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.session.id").value(s1))
                .andExpect(jsonPath("$.session.movements", hasSize(2)))
                .andExpect(jsonPath("$.session.movements[0].reason").value("Cambio"))
                .andExpect(jsonPath("$.session.movements[0].userName").value("Administrador"))
                .andExpect(jsonPath("$.session.counts", hasSize(3)))
                .andExpect(jsonPath("$.session.reconciliations[?(@.paymentMethod=='NEQUI')].label").value("Nequi"))
                .andExpect(jsonPath("$.session.reconciliations[?(@.paymentMethod=='NEQUI')].difference").value(-1000.0))
                .andExpect(jsonPath("$.session.reconciliations[?(@.legacy==true)].label")
                        .value("Transferencia sin especificar"))
                .andExpect(jsonPath("$.session.reconciliations[?(@.paymentMethod=='TRANSFER' && @.legacy==false)].label")
                        .value("Transferencia"))
                .andExpect(jsonPath("$.totalsByMethod", hasSize(4)))
                .andExpect(jsonPath("$.totalsByMethod[?(@.paymentMethod=='TRANSFER' && @.legacy==false)].total")
                        .value(15000.0))
                .andExpect(jsonPath("$.totalsByMethod[?(@.paymentMethod=='TRANSFER' && @.legacy==false)].billsCount")
                        .value(1));
        as("admin", get(SESSIONS + "/99999"), null).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("S16.3 GET /cash/history lista los movimientos de todos los turnos, el más reciente primero, con filtros y paginación (antes 404)")
    void movementHistory() throws Exception {
        long s1 = closedSession("2026-11-01T15:00:00Z", 1000, 1000, 1000, null, null, null);
        long s2 = closedSession("2026-11-02T15:00:00Z", 1000, 1000, 1000, null, null, null);
        movement(s1, "IN", 5000, "Cambio", "2026-11-01T16:00:00Z");
        movement(s1, "OUT", 2000, "Hielo", "2026-11-01T17:00:00Z");
        movement(s2, "OUT", 800, "Servilletas", "2026-11-03T04:30:00Z");

        as("admin", get(HISTORY), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].reason").value("Servilletas"))
                .andExpect(jsonPath("$.content[0].sessionId").value(s2))
                .andExpect(jsonPath("$.content[0].type").value("OUT"))
                .andExpect(jsonPath("$.content[0].amount").value(800.0))
                .andExpect(jsonPath("$.content[0].userName").value("Administrador"))
                .andExpect(jsonPath("$.content[2].reason").value("Cambio"));
        as("admin", get(HISTORY + "?sessionId=" + s1), null).andExpect(jsonPath("$.totalElements").value(2));
        as("admin", get(HISTORY + "?type=IN"), null)
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].reason").value("Cambio"));
        // 2026-11-03 04:30Z es 2 de noviembre en Bogotá.
        as("admin", get(HISTORY + "?from=2026-11-02&to=2026-11-02"), null)
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].reason").value("Servilletas"));
        as("admin", get(HISTORY + "?page=1&size=2"), null).andExpect(jsonPath("$.content", hasSize(1)));
        as("admin", get(HISTORY + "?from=2026-11-05&to=2026-11-01"), null).andExpect(status().isBadRequest());
        as("admin", get(HISTORY + "?type=OTHER"), null).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("S16.10 los movimientos de caja siguen siendo inmutables: no existen PUT ni DELETE de un movimiento")
    void movementsAreImmutable() throws Exception {
        long s1 = closedSession("2026-11-01T15:00:00Z", 1000, 1000, 1000, null, null, null);
        long movement = movement(s1, "IN", 5000, "Cambio", "2026-11-01T16:00:00Z");
        for (String path : List.of(CASH + "/current/movements/" + movement, HISTORY + "/" + movement,
                SESSIONS + "/" + s1 + "/movements/" + movement)) {
            as("admin", put(path), Map.of("amount", 1)).andExpect(status().is4xxClientError());
            as("admin", delete(path), null).andExpect(status().is4xxClientError());
        }
        as("admin", delete(HISTORY), null).andExpect(status().isMethodNotAllowed());
        as("admin", post(HISTORY), Map.of()).andExpect(status().isMethodNotAllowed());
        org.assertj.core.api.Assertions.assertThat(jdbcTemplate.queryForObject(
                "SELECT amount FROM cash_movement WHERE id = ?", java.math.BigDecimal.class, movement))
                .isEqualByComparingTo("5000");
    }

    // ---------- helpers ----------

    private long closedSession(String openedAt, long opening, long expected, long counted, String observations,
            Integer openAccountsCount, String openAccountsTotal) {
        Instant at = Instant.parse(openedAt);
        return jdbcTemplate.queryForObject("""
                INSERT INTO cash_session (status, opening_amount, opened_by, opened_at, closed_by, closed_at,
                       expected_cash, counted_cash, difference, observations, closed_with_open_accounts_count,
                       closed_with_open_accounts_total)
                VALUES ('CLOSED', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::numeric) RETURNING id
                """, Long.class, opening, adminId, Timestamp.from(at), adminId, Timestamp.from(at.plusSeconds(3600)),
                expected, counted, counted - expected, observations, openAccountsCount, openAccountsTotal);
    }

    private long movement(long session, String type, int amount, String reason, String createdAt) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO cash_movement (cash_session_id, type, amount, reason, user_id, created_at)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, session, type, amount, reason, adminId, Timestamp.from(Instant.parse(createdAt)));
    }

    private void bill(long session, String method, int total, boolean legacy) {
        int n = ++billSeq;
        boolean cash = "CASH".equals(method);
        boolean card = "CARD".equals(method);
        jdbcTemplate.update("""
                INSERT INTO bill (number, table_id, cash_session_id, cashier_id, payment_method, approval_code,
                                  transfer_reference, received_amount, change_amount, total, created_at,
                                  legacy_transfer)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now(), ?)
                """, "LC-H-" + n, tableId, session, adminId, method, card ? "AP-" + n : null,
                cash || card ? null : "REF-" + n, cash ? total : null, cash ? 0 : null, total, legacy);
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
