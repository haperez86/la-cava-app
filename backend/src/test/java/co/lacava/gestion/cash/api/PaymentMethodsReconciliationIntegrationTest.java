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

/**
 * Fase 2 (S1, S14): conciliación y cierre por balde (medio + marca de transferencia histórica) con Nequi, Daviplata,
 * Transferencia nueva, Transferencia sin especificar y Datáfono; el efectivo esperado sigue siendo solo efectivo.
 */
class PaymentMethodsReconciliationIntegrationTest extends IntegrationTest {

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
        tokens.put("admin", tokenOf("admin"));
        tableId = jdbcTemplate.queryForObject("""
                INSERT INTO dining_table (number, qr_token, pin, active, token_rotated_at, created_at)
                VALUES (7, 'qr-7', '1234', true, ?, ?) RETURNING id
                """, Long.class, Timestamp.from(NOW), Timestamp.from(NOW));
    }

    @Test
    @DisplayName("S1/S14 el arqueo concilia cada balde por separado: Transferencia, Datáfono, Nequi, Daviplata y Transferencia sin especificar")
    void reconciliationHasOneBucketPerMethodAndLegacyTransfer() throws Exception {
        long session = open(100000);
        bill(session, "NEQUI", 10000, false);
        bill(session, "DAVIPLATA", 20000, false);
        bill(session, "TRANSFER", 30000, false);
        bill(session, "TRANSFER", 40000, true);
        bill(session, "CARD", 45000, false);
        bill(session, "CASH", 5000, false);

        as("admin", get(CURRENT), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reconciliations", hasSize(5)))
                .andExpect(jsonPath("$.reconciliations[0].paymentMethod").value("TRANSFER"))
                .andExpect(jsonPath("$.reconciliations[0].legacy").value(false))
                .andExpect(jsonPath("$.reconciliations[0].label").value("Transferencia"))
                .andExpect(jsonPath("$.reconciliations[0].expected").value(30000.0))
                .andExpect(jsonPath("$.reconciliations[1].paymentMethod").value("CARD"))
                .andExpect(jsonPath("$.reconciliations[1].expected").value(45000.0))
                .andExpect(jsonPath("$.reconciliations[2].paymentMethod").value("NEQUI"))
                .andExpect(jsonPath("$.reconciliations[2].label").value("Nequi"))
                .andExpect(jsonPath("$.reconciliations[2].expected").value(10000.0))
                .andExpect(jsonPath("$.reconciliations[2].reported").value(nullValue()))
                .andExpect(jsonPath("$.reconciliations[2].result").value("PENDING"))
                .andExpect(jsonPath("$.reconciliations[3].paymentMethod").value("DAVIPLATA"))
                .andExpect(jsonPath("$.reconciliations[3].label").value("Daviplata"))
                .andExpect(jsonPath("$.reconciliations[3].expected").value(20000.0))
                .andExpect(jsonPath("$.reconciliations[4].paymentMethod").value("TRANSFER"))
                .andExpect(jsonPath("$.reconciliations[4].legacy").value(true))
                .andExpect(jsonPath("$.reconciliations[4].label").value("Transferencia sin especificar"))
                .andExpect(jsonPath("$.reconciliations[4].expected").value(40000.0))
                .andExpect(jsonPath("$.reconciliations[4].billsCount").value(1));
    }

    @Test
    @DisplayName("S1 el efectivo esperado solo suma efectivo: Nequi, Daviplata, Transferencia y Datáfono no lo cambian")
    void expectedCashIgnoresDigitalMethods() throws Exception {
        long session = open(100000);
        bill(session, "NEQUI", 10000, false);
        bill(session, "DAVIPLATA", 20000, false);
        bill(session, "TRANSFER", 30000, false);
        bill(session, "TRANSFER", 40000, true);
        bill(session, "CARD", 45000, false);

        as("admin", get(CURRENT), null)
                .andExpect(jsonPath("$.cashSales").value(0.0))
                .andExpect(jsonPath("$.expectedCash").value(100000.0));
        bill(session, "CASH", 5000, false);
        as("admin", get(CURRENT), null)
                .andExpect(jsonPath("$.cashSales").value(5000.0))
                .andExpect(jsonPath("$.expectedCash").value(105000.0));
        assertThat(count("cash_movement")).isZero();
    }

    @Test
    @DisplayName("S1/S14 el reportado se guarda y se concilia por balde: diferencia y estado de cada uno")
    void reportedIsSavedPerBucket() throws Exception {
        long session = open(100000);
        bill(session, "NEQUI", 10000, false);
        bill(session, "DAVIPLATA", 20000, false);
        bill(session, "TRANSFER", 30000, false);
        bill(session, "TRANSFER", 40000, true);

        saveCount(Map.of("nequiReported", 9000, "daviplataReported", 20000, "transferReported", 31000,
                "legacyTransferReported", 40000))
                .andExpect(jsonPath("$.reconciliations[0].result").value("OVER"))
                .andExpect(jsonPath("$.reconciliations[0].difference").value(1000.0))
                .andExpect(jsonPath("$.reconciliations[2].result").value("SHORT"))
                .andExpect(jsonPath("$.reconciliations[2].difference").value(-1000.0))
                .andExpect(jsonPath("$.reconciliations[3].result").value("EXACT"))
                .andExpect(jsonPath("$.reconciliations[4].result").value("EXACT"));
        assertThat(count("cash_reconciliation")).isEqualTo(4);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT string_agg(payment_method || ':' || legacy || ':' || reported, ',' ORDER BY payment_method, legacy)
                  FROM cash_reconciliation WHERE cash_session_id = ?
                """, String.class, session))
                .isEqualTo("DAVIPLATA:false:20000.00,NEQUI:false:9000.00,TRANSFER:false:31000.00,"
                        + "TRANSFER:true:40000.00");

        saveCountRaw(Map.of("nequiReported", -1)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("nequiReported"));
        saveCountRaw(Map.of("legacyTransferReported", new java.math.BigDecimal("1.001")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("legacyTransferReported"));
    }

    @Test
    @DisplayName("S1/S14 el cierre se bloquea (409) y nombra cada balde con facturas sin reportado")
    void closeIsBlockedPerBucket() throws Exception {
        long session = open(100000);
        bill(session, "NEQUI", 10000, false);
        bill(session, "TRANSFER", 40000, true);
        bill(session, "CARD", 45000, false);
        saveCount(Map.of("cardReported", 45000));

        as("admin", post(CLOSE), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(
                        CashService.RECONCILIATION_REQUIRED.formatted("Nequi y Transferencia sin especificar")));
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM cash_session", String.class)).isEqualTo("OPEN");

        saveCount(Map.of("cardReported", 45000, "nequiReported", 10000));
        as("admin", post(CLOSE), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(
                        CashService.RECONCILIATION_REQUIRED.formatted("Transferencia sin especificar")));
    }

    @Test
    @DisplayName("S14 un turno abierto con TRANSFER histórica y nueva cierra y guarda ambos baldes sin mezclarlos")
    void closeStoresLegacyAndNewTransferSeparately() throws Exception {
        long session = open(100000);
        bill(session, "TRANSFER", 30000, false);
        bill(session, "TRANSFER", 40000, true);
        bill(session, "DAVIPLATA", 20000, false);
        saveCount(Map.of("transferReported", 30000, "legacyTransferReported", 39000, "daviplataReported", 20000));

        as("admin", post(CLOSE), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.reconciliations", hasSize(5)))
                .andExpect(jsonPath("$.reconciliations[0].expected").value(30000.0))
                .andExpect(jsonPath("$.reconciliations[0].result").value("EXACT"))
                .andExpect(jsonPath("$.reconciliations[4].legacy").value(true))
                .andExpect(jsonPath("$.reconciliations[4].expected").value(40000.0))
                .andExpect(jsonPath("$.reconciliations[4].difference").value(-1000.0))
                .andExpect(jsonPath("$.reconciliations[4].result").value("SHORT"));
        assertThat(jdbcTemplate.queryForObject("""
                SELECT string_agg(payment_method || ':' || legacy || ':' || expected || ':' || reported || ':'
                       || bills_count, ',' ORDER BY payment_method, legacy)
                  FROM cash_reconciliation WHERE cash_session_id = ?
                """, String.class, session))
                .isEqualTo("CARD:false:0.00:0.00:0,DAVIPLATA:false:20000.00:20000.00:1,NEQUI:false:0.00:0.00:0,"
                        + "TRANSFER:false:30000.00:30000.00:1,TRANSFER:true:40000.00:39000.00:1");
    }

    @Test
    @DisplayName("S14 sin transferencias históricas el arqueo no muestra el balde histórico")
    void legacyBucketIsHiddenWithoutHistoricalTransfers() throws Exception {
        long session = open(100000);
        bill(session, "TRANSFER", 30000, false);

        as("admin", get(CURRENT), null).andExpect(jsonPath("$.reconciliations", hasSize(4)));
    }

    @Test
    @DisplayName("S1/S14 lista las facturas del turno por balde: NEQUI, DAVIPLATA, TRANSFER nuevas y TRANSFER históricas")
    void listsBillsByBucket() throws Exception {
        long session = open(100000);
        bill(session, "TRANSFER", 30000, false);
        bill(session, "TRANSFER", 40000, true);
        bill(session, "NEQUI", 10000, false);
        bill(session, "DAVIPLATA", 20000, false);
        String base = CASH + "/sessions/" + session + "/reconciliations/";

        as("admin", get(base + "TRANSFER/bills"), null)
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].total").value(30000.0));
        as("admin", get(base + "TRANSFER/bills").param("legacy", "true"), null)
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].total").value(40000.0));
        as("admin", get(base + "NEQUI/bills"), null)
                .andExpect(jsonPath("$.content[0].transferReference").value("REF-3"));
        as("admin", get(base + "DAVIPLATA/bills"), null)
                .andExpect(jsonPath("$.content[0].total").value(20000.0));
        as("admin", get(base + "CARD/bills").param("legacy", "true"), null).andExpect(status().isBadRequest());
    }

    // ---------- helpers ----------

    private long open(long amount) throws Exception {
        as("admin", post(CASH + "/sessions"), Map.of("openingAmount", amount)).andExpect(status().isCreated());
        return jdbcTemplate.queryForObject("SELECT max(id) FROM cash_session", Long.class);
    }

    /** Factura insertada directo; {@code legacy} simula un cobro TRANSFER anterior a la migración V15. */
    private void bill(long session, String method, int total, boolean legacy) {
        int n = ++billSeq;
        boolean cash = "CASH".equals(method);
        boolean card = "CARD".equals(method);
        jdbcTemplate.update("""
                INSERT INTO bill (number, table_id, cash_session_id, cashier_id, payment_method, approval_code,
                                  transfer_reference, received_amount, change_amount, total, created_at,
                                  legacy_transfer)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, "LC-R-" + n, tableId, session, adminId, method, card ? "AP-" + n : null,
                cash || card ? null : "REF-" + n, cash ? total : null, cash ? 0 : null, total,
                Timestamp.from(NOW.plusSeconds(n)), legacy);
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
