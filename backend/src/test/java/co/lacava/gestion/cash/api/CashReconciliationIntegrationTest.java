package co.lacava.gestion.cash.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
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

import co.lacava.gestion.cash.application.CashService;
import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.ObjectMapper;

/** LCV-HU-32: conciliación de datáfono y transferencias en el arqueo y el cierre (D55). CA1 vive en Billing. */
class CashReconciliationIntegrationTest extends IntegrationTest {

    private static final String CASH = "/api/v1/cash";
    private static final String CURRENT = CASH + "/current";
    private static final String COUNT = CURRENT + "/count";
    private static final String CLOSE = CURRENT + "/close";
    private static final Instant NOW = Instant.parse("2026-11-28T15:00:00Z");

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
        for (String username : List.of("admin", "camila")) {
            tokens.put(username, tokenOf(username));
        }
        tableId = jdbcTemplate.queryForObject("""
                INSERT INTO dining_table (number, qr_token, pin, active, token_rotated_at, created_at)
                VALUES (7, 'qr-7', '1234', true, ?, ?) RETURNING id
                """, Long.class, Timestamp.from(NOW), Timestamp.from(NOW));
    }

    @Test
    @DisplayName("CA2 el arqueo trae esperado por medio (facturas del turno), reportado pendiente, diferencia y estado")
    void ca2ShowsExpectedPerMethodAsPending() throws Exception {
        long session = open(100000);
        bill(session, "TRANSFER", 30000, null, "TRF-1");
        bill(session, "TRANSFER", 20000, null, "TRF-2");
        bill(session, "CARD", 45000, "AP-1", null);
        bill(session, "CASH", 10000, null, null);

        as("admin", get(CURRENT), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reconciliations", hasSize(4)))
                .andExpect(jsonPath("$.reconciliations[0].expected").value(50000.0))
                .andExpect(jsonPath("$.reconciliations[0].reported").value(nullValue()))
                .andExpect(jsonPath("$.reconciliations[0].result").value("PENDING"))
                .andExpect(jsonPath("$.reconciliations[0].billsCount").value(2))
                .andExpect(jsonPath("$.reconciliations[1].expected").value(45000.0))
                .andExpect(jsonPath("$.reconciliations[1].result").value("PENDING"));
    }

    @Test
    @DisplayName("CA2 reportado en el mismo PUT del conteo: diferencia = reportado - esperado y estado Exacto, Faltante o Sobrante")
    void ca2ReportedAndStatus() throws Exception {
        long session = open(100000);
        bill(session, "TRANSFER", 50000, null, "TRF-1");
        bill(session, "CARD", 45000, "AP-1", null);

        saveCount(Map.of("cardReported", 40000, "transferReported", 50000))
                .andExpect(jsonPath("$.reconciliations[1].reported").value(40000.0))
                .andExpect(jsonPath("$.reconciliations[1].difference").value(-5000.0))
                .andExpect(jsonPath("$.reconciliations[1].result").value("SHORT"))
                .andExpect(jsonPath("$.reconciliations[0].difference").value(0.0))
                .andExpect(jsonPath("$.reconciliations[0].result").value("EXACT"));

        saveCount(Map.of("cardReported", new java.math.BigDecimal("45000.50"), "transferReported", 51000))
                .andExpect(jsonPath("$.reconciliations[1].result").value("OVER"))
                .andExpect(jsonPath("$.reconciliations[1].difference").value(0.5))
                .andExpect(jsonPath("$.reconciliations[0].difference").value(1000.0))
                .andExpect(jsonPath("$.reconciliations[0].result").value("OVER"));
        assertThat(count("cash_reconciliation")).isEqualTo(2);

        // Vaciar un reportado lo devuelve a pendiente y borra lo guardado.
        saveCount(Map.of("transferReported", 50000))
                .andExpect(jsonPath("$.reconciliations[1].result").value("PENDING"));
        assertThat(count("cash_reconciliation")).isEqualTo(1);
    }

    @Test
    @DisplayName("CA2 un reportado negativo o con más de 2 decimales es 400 y no se guarda nada")
    void ca2ReportedValidation() throws Exception {
        open(100000);
        saveCountRaw(Map.of("cardReported", -1))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("cardReported"));
        saveCountRaw(Map.of("transferReported", new java.math.BigDecimal("10.001")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("transferReported"));
        assertThat(count("cash_reconciliation")).isZero();
    }

    @Test
    @DisplayName("CA3 el cierre se bloquea (409) si un medio con facturas no tiene reportado, y no cierra el turno")
    void ca3CloseBlockedWithoutReported() throws Exception {
        long session = open(100000);
        bill(session, "CARD", 45000, "AP-1", null);
        bill(session, "TRANSFER", 10000, null, "TRF-1");
        saveCount(Map.of("transferReported", 10000));

        as("admin", post(CLOSE), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(CashService.RECONCILIATION_REQUIRED.formatted("Datáfono")));
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM cash_session", String.class)).isEqualTo("OPEN");
        as("camila", get(CURRENT), null).andExpect(status().isOk());
    }

    @Test
    @DisplayName("CA3 las diferencias no bloquean y quedan guardadas por turno y medio; un medio sin facturas cierra con 0")
    void ca3DifferencesDoNotBlockAndAreStored() throws Exception {
        long session = open(100000);
        bill(session, "CARD", 45000, "AP-1", null);
        saveCount(Map.of("cardReported", 44000));

        as("admin", post(CLOSE), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.reconciliations[1].difference").value(-1000.0))
                .andExpect(jsonPath("$.reconciliations[1].result").value("SHORT"))
                .andExpect(jsonPath("$.reconciliations[0].reported").value(0.0))
                .andExpect(jsonPath("$.reconciliations[0].result").value("EXACT"));

        assertThat(jdbcTemplate.queryForObject("""
                SELECT string_agg(payment_method || ':' || expected || ':' || reported || ':' || difference
                       || ':' || bills_count, ',' ORDER BY payment_method)
                  FROM cash_reconciliation WHERE cash_session_id = ?
                """, String.class, session))
                .isEqualTo("CARD:45000.00:44000.00:-1000.00:1,DAVIPLATA:0.00:0.00:0.00:0,NEQUI:0.00:0.00:0.00:0,"
                        + "TRANSFER:0.00:0.00:0.00:0");
    }

    @Test
    @DisplayName("CA3 (S16) una factura cobrada después de guardar el arqueo bloquea el cierre (COUNT_STALE); al reconfirmar, el cierre usa el esperado con esa factura")
    void ca3CloseRecomputesExpected() throws Exception {
        long session = open(100000);
        bill(session, "TRANSFER", 10000, null, "TRF-1");
        saveCount(Map.of("transferReported", 10000));
        bill(session, "TRANSFER", 5000, null, "TRF-2");

        // Antes (Fase 2) el cierre recalculaba en vivo sin avisar; desde S16 exige reconfirmar el conteo.
        as("admin", post(CLOSE), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COUNT_STALE"));
        assertThat(count("cash_session WHERE status = 'OPEN'")).isEqualTo(1);

        saveCount(Map.of("transferReported", 10000));
        as("admin", post(CLOSE), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reconciliations[0].expected").value(15000.0))
                .andExpect(jsonPath("$.reconciliations[0].difference").value(-5000.0))
                .andExpect(jsonPath("$.reconciliations[0].billsCount").value(2));
    }

    @Test
    @DisplayName("CA4 lista las facturas del turno por medio, la más reciente primero, con aprobación o referencia")
    void ca4ListsBillsOfTheShiftByMethod() throws Exception {
        long session = open(100000);
        bill(session, "TRANSFER", 30000, null, "TRF-1");
        bill(session, "CARD", 45000, "AP-1", null);
        bill(session, "TRANSFER", 20000, null, "TRF-2");
        bill(session, "CASH", 10000, null, null);

        as("admin", get(CASH + "/sessions/" + session + "/reconciliations/TRANSFER/bills"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].transferReference").value("TRF-2"))
                .andExpect(jsonPath("$.content[0].total").value(20000.0))
                .andExpect(jsonPath("$.content[0].tableNumber").value(7))
                .andExpect(jsonPath("$.content[1].transferReference").value("TRF-1"));
        as("admin", get(CASH + "/sessions/" + session + "/reconciliations/CARD/bills").param("size", "1"), null)
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].approvalCode").value("AP-1"));
        as("admin", get(CASH + "/sessions/999/reconciliations/CARD/bills"), null)
                .andExpect(status().isNotFound());
        as("admin", get(CASH + "/sessions/" + session + "/reconciliations/CASH/bills"), null)
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("CA2 solo el Administrador reporta, cierra y lista facturas por medio: el Cajero recibe 403 (D52)")
    void onlyAdminOperatesReconciliation() throws Exception {
        long session = open(100000);

        as("camila", put(COUNT), Map.of("counts", List.of(), "cardReported", 1)).andExpect(status().isForbidden());
        as("camila", get(CASH + "/sessions/" + session + "/reconciliations/CARD/bills"), null)
                .andExpect(status().isForbidden());
        as("camila", post(CLOSE), null).andExpect(status().isForbidden());
    }

    // ---------- helpers ----------

    private long open(long amount) throws Exception {
        as("admin", post(CASH + "/sessions"), Map.of("openingAmount", amount)).andExpect(status().isCreated());
        return jdbcTemplate.queryForObject("SELECT max(id) FROM cash_session", Long.class);
    }

    /** Factura insertada directo (sin pasar por el cobro) para fijar el escenario de la conciliación. */
    private void bill(long session, String method, int total, String approval, String reference) {
        int n = ++billSeq;
        jdbcTemplate.update("""
                INSERT INTO bill (number, table_id, cash_session_id, cashier_id, payment_method, approval_code,
                                  transfer_reference, received_amount, change_amount, total, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, "LC-R-" + n, tableId, session, adminId, method, approval, reference,
                "CASH".equals(method) ? total : null, "CASH".equals(method) ? 0 : null, total,
                Timestamp.from(NOW.plusSeconds(n)));
    }

    private ResultActions saveCount(Map<String, Object> reported) throws Exception {
        Map<String, Object> body = new HashMap<>(reported);
        body.put("counts", List.of(Map.of("denomination", 100000, "quantity", 1)));
        return as("admin", put(COUNT), body).andExpect(status().isOk());
    }

    private ResultActions saveCountRaw(Map<String, Object> reported) throws Exception {
        Map<String, Object> body = new HashMap<>(reported);
        body.put("counts", List.of());
        return as("admin", put(COUNT), body);
    }

    private int count(String table) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM " + table, Integer.class);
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
