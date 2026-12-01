package co.lacava.gestion.reports.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.ObjectMapper;

/** LCV-HU-26: exportaciones CSV (D60). El reloj queda el 30 de noviembre a las 23:30 en Bogotá. */
class CsvExportIntegrationTest extends IntegrationTest {

    private static final String BASE = "/api/v1/reports/export/";
    private static final List<String> ENDPOINTS = List.of("sales.csv", "inventory.csv", "movements.csv", "cash.csv");
    private static final String ZERO_BUCKET = "0.00;0.00;0.00;Exacto";
    private static final Instant NOW = Instant.parse("2026-12-01T04:30:00Z");
    private static final String NOV_START = "2026-11-01T05:00:00Z";
    private static final String OCT_LAST = "2026-11-01T04:59:59Z";

    @Autowired
    private UserService users;

    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, String> tokens = new HashMap<>();
    private final AtomicInteger sequence = new AtomicInteger();
    private long adminId;
    private long cashierId;
    private long waiterId;
    private long sessionId;
    private long tableId;
    private long copa;

    @BeforeEach
    void setUp() throws Exception {
        adminId = users.create("admin", "Administrador", "admin123", Role.ADMIN).getId();
        cashierId = users.create("camila", "Camila Torres", "camila123", Role.CASHIER).getId();
        waiterId = users.create("laura", "Laura Gómez", "laura123", Role.WAITER).getId();
        users.create("jorge", "Jorge Ruiz", "jorge123", Role.KITCHEN);
        for (String username : List.of("admin", "camila", "laura", "jorge")) {
            tokens.put(username, tokenOf(username));
        }
        clock.fixAt(NOW);
        jdbcTemplate.update("INSERT INTO category (name) VALUES ('Carta')");
        copa = product("Copa; \"de la casa\"", 18000);
        tableId = jdbcTemplate.queryForObject("""
                INSERT INTO dining_table (number, qr_token, pin, active, token_rotated_at, created_at)
                VALUES (3, 'qr-3', '1234', true, ?, ?) RETURNING id
                """, Long.class, Timestamp.from(NOW), Timestamp.from(NOW));
        sessionId = jdbcTemplate.queryForObject("""
                INSERT INTO cash_session (status, opening_amount, opened_by, opened_at)
                VALUES ('OPEN', 50000, ?, ?) RETURNING id
                """, Long.class, adminId, Timestamp.from(Instant.parse("2026-11-10T14:00:00Z")));
    }

    @Test
    @DisplayName("CA1 ventas: encabezados y una fila por factura del rango con mesero, cliente, medio y referencia")
    void ca1SalesCsv() throws Exception {
        bill("2026-11-15T15:00:00Z", 30000, "CASH", null, null, "Ana; \"Gómez\"");
        bill("2026-11-16T15:00:00Z", 50000, "TRANSFER", "REF-99", "Ref", null);
        bill(OCT_LAST, 7000, "CASH", null, null, null);

        MvcResult result = as("admin", get(BASE + "sales.csv").param("from", "2026-11-01").param("to", "2026-11-30"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", containsString("text/csv")))
                .andExpect(header().string("Content-Disposition",
                        containsString("ventas-la-cava-2026-11-01_2026-11-30.csv")))
                .andReturn();
        List<String> lines = lines(result);

        assertThat(lines.get(0)).isEqualTo("﻿Factura;Fecha;Cuenta;Mesero(s);Cajero;Cliente;Documento;"
                + "Medio de pago;Referencia / aprobación;Total");
        assertThat(lines).hasSize(3);
        // Hora de Bogotá, cliente con ; y comillas escapados, total con punto decimal.
        assertThat(lines.get(1)).isEqualTo(
                "LC-T-1;15/11/2026 10:00;Mesa 3;Laura Gómez;Camila Torres;\"Ana; \"\"Gómez\"\"\";;Efectivo;;30000.00");
        assertThat(lines.get(2)).startsWith("LC-T-2;16/11/2026 10:00;Mesa 3;Laura Gómez;Camila Torres;;;Transferencia;"
                + "REF-99;50000.00");
    }

    @Test
    @DisplayName("S1/S14 ventas: Nequi, Daviplata, Transferencia y Transferencia sin especificar salen con su rótulo")
    void s1SalesCsvLabelsEachPaymentMethod() throws Exception {
        bill("2026-11-15T15:00:00Z", 10000, "NEQUI", "NQ-1", null, null);
        bill("2026-11-15T16:00:00Z", 20000, "DAVIPLATA", "DV-1", null, null);
        bill("2026-11-15T17:00:00Z", 30000, "TRANSFER", "TRF-NEW", null, null);
        bill("2026-11-15T18:00:00Z", 40000, "TRANSFER", "REF-OLD", null, null);
        jdbcTemplate.update("UPDATE bill SET legacy_transfer = true WHERE transfer_reference = 'REF-OLD'");

        List<String> lines = lines(as("admin", get(BASE + "sales.csv").param("from", "2026-11-01")
                .param("to", "2026-11-30")).andExpect(status().isOk()).andReturn());

        assertThat(lines).hasSize(5);
        assertThat(lines.get(1)).contains(";Nequi;NQ-1;10000.00");
        assertThat(lines.get(2)).contains(";Daviplata;DV-1;20000.00");
        assertThat(lines.get(3)).contains(";Transferencia;TRF-NEW;30000.00");
        assertThat(lines.get(4)).contains(";Transferencia sin especificar;REF-OLD;40000.00");
    }

    @Test
    @DisplayName("S1/S14 caja: la conciliación del CSV separa Nequi, Daviplata, Transferencias e históricas")
    void s1CashCsvReconcilesEachBucketSeparately() throws Exception {
        bill("2026-11-15T15:00:00Z", 10000, "NEQUI", "NQ-1", null, null);
        bill("2026-11-15T16:00:00Z", 20000, "DAVIPLATA", "DV-1", null, null);
        bill("2026-11-15T17:00:00Z", 30000, "TRANSFER", "TRF-NEW", null, null);
        bill("2026-11-15T18:00:00Z", 40000, "TRANSFER", "REF-OLD", null, null);
        jdbcTemplate.update("UPDATE bill SET legacy_transfer = true WHERE transfer_reference = 'REF-OLD'");
        jdbcTemplate.update("""
                INSERT INTO cash_reconciliation (cash_session_id, payment_method, legacy, expected, reported,
                                                 difference, bills_count) VALUES (?, 'NEQUI', false, 10000, 9000, -1000, 1)
                """, sessionId);

        List<String> lines = lines(as("admin", get(BASE + "cash.csv").param("from", "2026-11-01")
                .param("to", "2026-11-30")).andExpect(status().isOk()).andReturn());

        // Datáfono sin facturas; transferencias nuevas 30000 y históricas 40000 pendientes; Nequi reportado 9000.
        assertThat(lines.get(1)).endsWith(";0.00;0.00;0.00;Exacto;30000.00;;;Pendiente;"
                + "10000.00;9000.00;-1000.00;Faltante;20000.00;;;Pendiente;40000.00;;;Pendiente");
    }

    @Test
    @DisplayName("CA1 inventario: foto con producto escapado, estado y vencimiento")
    void ca1InventoryCsv() throws Exception {
        jdbcTemplate.update("""
                INSERT INTO stock_lot (product_id, quantity_received, quantity_available, expires_on, received_at,
                                       created_by) VALUES (?, 10, 4, '2026-12-30', ?, ?)
                """, copa, Timestamp.from(NOW), adminId);
        jdbcTemplate.update("UPDATE product SET min_stock = 6 WHERE id = ?", copa);
        product("Agua", 3000);

        List<String> lines = lines(as("admin", get(BASE + "inventory.csv")).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        containsString("inventario-la-cava-2026-11-30.csv")))
                .andReturn());

        assertThat(lines.get(0)).isEqualTo("﻿Producto;Categoría;Temporada;Temporada hasta;Disponible;Mínimo;"
                + "Próximo vencimiento;Unidades vencidas;Estado");
        assertThat(lines).contains("Agua;Carta;;;0;0;;0;Agotado",
                "\"Copa; \"\"de la casa\"\"\";Carta;;;4;6;30/12/2026;0;Stock bajo");
    }

    @Test
    @DisplayName("CA1 movimientos: filas del rango con tipo de salida, notas y usuario; fuera del rango no salen")
    void ca1MovementsCsv() throws Exception {
        jdbcTemplate.update("INSERT INTO output_type (name) VALUES (?)", "Merma");
        movement("2026-11-12T15:00:00Z", "MANUAL_OUT", -2, "Se cayó; \"una\"", "Merma", 99, 97);
        movement("2026-11-13T15:00:00Z", "LOT_IN", 10, null, null, 97, 107);
        movement(OCT_LAST, "LOT_IN", 99, "viejo", null, 0, 99);

        List<String> lines = lines(as("admin", get(BASE + "movements.csv").param("month", "2026-11"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        containsString("movimientos-la-cava-2026-11-01_2026-11-30.csv")))
                .andReturn());

        assertThat(lines.get(0)).isEqualTo("﻿Fecha;Producto;Lote;Tipo;Tipo de salida;Cantidad;Nota;Pedido;"
                + "Usuario");
        assertThat(lines).hasSize(3);
        // Más reciente primero.
        assertThat(lines.get(1)).isEqualTo("13/11/2026 10:00;\"Copa; \"\"de la casa\"\"\";;Entrada de lote;;10;;;"
                + "Administrador");
        assertThat(lines.get(2)).isEqualTo("12/11/2026 10:00;\"Copa; \"\"de la casa\"\"\";;Salida manual;Merma;-2;"
                + "\"Se cayó; \"\"una\"\"\";;Administrador");
    }

    @Test
    @DisplayName("CA2 caja: turno, movimientos, arqueo y conciliación por medio en una fila por turno")
    void ca2CashCsv() throws Exception {
        // Turno abierto: base 50000, efectivo 30000, entrada 5000, salida 2000; datáfono 40000 sin reportar.
        bill("2026-11-15T15:00:00Z", 30000, "CASH", null, null, null);
        bill("2026-11-15T16:00:00Z", 40000, "CARD", null, null, null);
        cashMovement("IN", 5000);
        cashMovement("OUT", 2000);
        // Turno cerrado con conciliación de transferencias guardada.
        long closed = jdbcTemplate.queryForObject("""
                INSERT INTO cash_session (status, opening_amount, opened_by, opened_at, closed_by, closed_at,
                                          expected_cash, counted_cash, difference)
                VALUES ('CLOSED', 10000, ?, ?, ?, ?, 10000, 9000, -1000) RETURNING id
                """, Long.class, adminId, Timestamp.from(Instant.parse("2026-11-05T14:00:00Z")), adminId,
                Timestamp.from(Instant.parse("2026-11-05T23:00:00Z")));
        jdbcTemplate.update("""
                INSERT INTO cash_reconciliation (cash_session_id, payment_method, expected, reported, difference,
                                                 bills_count) VALUES (?, 'TRANSFER', 8000, 8500, 500, 1)
                """, closed);

        List<String> lines = lines(as("admin", get(BASE + "cash.csv").param("from", "2026-11-01")
                .param("to", "2026-11-30")).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        containsString("caja-la-cava-2026-11-01_2026-11-30.csv")))
                .andReturn());

        assertThat(lines.get(0)).isEqualTo("﻿Turno;Estado;Apertura;Cierre;Abrió;Cerró;Base;Ventas en efectivo;"
                + "Entradas;Salidas;Efectivo esperado;Efectivo contado;Diferencia;Resultado;Datáfono esperado;"
                + "Datáfono reportado;Datáfono diferencia;Datáfono resultado;Transferencias esperado;"
                + "Transferencias reportado;Transferencias diferencia;Transferencias resultado;Nequi esperado;Nequi reportado;"
                + "Nequi diferencia;Nequi resultado;Daviplata esperado;Daviplata reportado;Daviplata diferencia;"
                + "Daviplata resultado;Transferencia sin especificar esperado;Transferencia sin especificar reportado;"
                + "Transferencia sin especificar diferencia;Transferencia sin especificar resultado");
        assertThat(lines).hasSize(3);
        // Cerrado primero (más antiguo): faltante de 1000 en efectivo y transferencias con sobrante.
        assertThat(lines.get(1)).isEqualTo(closed + ";Cerrado;05/11/2026 09:00;05/11/2026 18:00;Administrador;"
                + "Administrador;10000.00;0.00;0.00;0.00;10000.00;9000.00;-1000.00;Faltante;0.00;0.00;0.00;Exacto;"
                + "8000.00;8500.00;500.00;Sobrante;" + ZERO_BUCKET + ";" + ZERO_BUCKET + ";" + ZERO_BUCKET);
        // Abierto: esperado = 50000 + 30000 + 5000 - 2000; datáfono pendiente; transferencias en cero.
        assertThat(lines.get(2)).isEqualTo(sessionId + ";Abierto;10/11/2026 09:00;;Administrador;;50000.00;"
                + "30000.00;5000.00;2000.00;83000.00;;;;40000.00;;;Pendiente;0.00;0.00;0.00;Exacto;" + ZERO_BUCKET + ";"
                + ZERO_BUCKET + ";" + ZERO_BUCKET);
    }

    @Test
    @DisplayName("CA3 solo el Administrador: cajero, mesero y cocina reciben 403 y sin token 401")
    void ca3OnlyAdmin() throws Exception {
        for (String endpoint : ENDPOINTS) {
            for (String username : List.of("camila", "laura", "jorge")) {
                as(username, get(BASE + endpoint)).andExpect(status().isForbidden());
            }
            mockMvc.perform(get(BASE + endpoint)).andExpect(status().isUnauthorized());
            as("admin", get(BASE + endpoint)).andExpect(status().isOk());
        }
    }

    @Test
    @DisplayName("CA3 Excel: BOM UTF-8 y un solo separador ; en cada fila de cada archivo")
    void ca3BomAndConsistentSeparator() throws Exception {
        bill("2026-11-15T15:00:00Z", 30000, "CASH", null, null, null);
        movement("2026-11-12T15:00:00Z", "LOT_IN", 3, null, null, 0, 3);
        for (String endpoint : ENDPOINTS) {
            MvcResult result = as("admin", get(BASE + endpoint).param("month", "2026-11")).andExpect(status().isOk())
                    .andReturn();
            byte[] bytes = result.getResponse().getContentAsByteArray();
            assertThat(bytes).startsWith(0xEF, 0xBB, 0xBF);
            List<String> lines = lines(result);
            long columns = lines.get(0).chars().filter(c -> c == ';').count();
            // Las filas de datos sin celdas con ; ni comillas tienen las mismas columnas que el encabezado.
            assertThat(lines.get(0)).doesNotContain(",");
            lines.stream().skip(1).filter(l -> !l.contains("\"")).forEach(
                    l -> assertThat(l.chars().filter(c -> c == ';').count()).isEqualTo(columns));
        }
    }

    @Test
    @DisplayName("CA3 rango inválido, incompleto o de más de 366 días es 400 en los archivos con rango")
    void ca3InvalidRange() throws Exception {
        for (String endpoint : List.of("sales.csv", "movements.csv", "cash.csv")) {
            as("admin", get(BASE + endpoint).param("from", "2026-11-30").param("to", "2026-11-01"))
                    .andExpect(status().isBadRequest());
            as("admin", get(BASE + endpoint).param("from", "2026-11-01")).andExpect(status().isBadRequest());
            as("admin", get(BASE + endpoint).param("from", "2025-01-01").param("to", "2026-11-30"))
                    .andExpect(status().isBadRequest());
        }
    }

    private long product(String name, int price) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO product (name, category_id, price, created_at, updated_at)
                VALUES (?, (SELECT id FROM category LIMIT 1), ?, ?, ?) RETURNING id
                """, Long.class, name, price, Timestamp.from(NOW), Timestamp.from(NOW));
    }

    /** Factura con un pedido cerrado del mesero Laura. */
    private void bill(String createdAt, int total, String method, String reference, String kind, String customer) {
        int n = sequence.incrementAndGet();
        boolean cash = method.equals("CASH");
        long billId = jdbcTemplate.queryForObject("""
                INSERT INTO bill (number, table_id, cash_session_id, cashier_id, payment_method, approval_code,
                                  transfer_reference, received_amount, change_amount, total, customer_name, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, "LC-T-" + n, tableId, sessionId, cashierId, method,
                method.equals("CARD") ? "AP1" : null, !method.equals("CASH") && !method.equals("CARD") ? reference : null,
                cash ? total : null, cash ? 0 : null, total, customer, Timestamp.from(Instant.parse(createdAt)));
        Timestamp created = Timestamp.from(Instant.parse(createdAt));
        jdbcTemplate.update("""
                INSERT INTO customer_order (table_id, waiter_id, created_by, status, created_at, bill_id)
                VALUES (?, ?, ?, 'CLOSED', ?, ?)
                """, tableId, waiterId, waiterId, created, billId);
    }

    private void movement(String createdAt, String type, int quantity, String note, String outputType,
            int previousStock, int newStock) {
        jdbcTemplate.update("""
                INSERT INTO stock_movement (product_id, type, quantity, note, user_id, created_at, output_type_id,
                                            previous_stock, new_stock, origin)
                VALUES (?, ?, ?, ?, ?, ?, (SELECT id FROM output_type WHERE name = ?), ?, ?, 'INVENTORY')
                """, copa, type, quantity, note, adminId, Timestamp.from(Instant.parse(createdAt)), outputType,
                previousStock, newStock);
    }

    private void cashMovement(String type, int amount) {
        jdbcTemplate.update("""
                INSERT INTO cash_movement (cash_session_id, type, amount, reason, user_id, created_at)
                VALUES (?, ?, ?, 'prueba', ?, ?)
                """, sessionId, type, amount, adminId, Timestamp.from(Instant.parse(NOV_START)));
    }

    private static List<String> lines(MvcResult result) throws Exception {
        String body = new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        return List.of(body.split("\r\n"));
    }

    private ResultActions as(String username, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header("Authorization", "Bearer " + tokens.get(username)));
    }

    private String tokenOf(String username) throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", username + "123"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("token").asString();
    }
}
