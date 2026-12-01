package co.lacava.gestion.reports.api;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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

/**
 * LCV-HU-20: informe mensual y Excel (D49). El reloj queda el 30 de noviembre a las 23:30 en Bogotá
 * (2026-12-01T04:30Z): el mes en curso es 2026-11 y sus bordes (UTC-5) quedan a prueba.
 */
class MonthlyReportIntegrationTest extends IntegrationTest {

    private static final String MONTHLY = "/api/v1/reports/monthly";
    private static final String XLSX = "/api/v1/reports/monthly.xlsx";
    private static final Instant NOW = Instant.parse("2026-12-01T04:30:00Z");
    private static final String NOV_START = "2026-11-01T05:00:00Z";
    private static final String NOV_END_LAST = "2026-12-01T04:59:59Z";
    private static final String OCT_LAST = "2026-11-01T04:59:59Z";
    private static final String DEC_START = "2026-12-01T05:00:00Z";

    @Autowired
    private UserService users;

    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, String> tokens = new HashMap<>();
    private final AtomicInteger sequence = new AtomicInteger();
    private long adminId;
    private long cashierId;
    private long cashSessionId;
    private long copa;
    private long tabla;
    private long cerveza;

    @BeforeEach
    void setUp() throws Exception {
        adminId = users.create("admin", "Administrador", "admin123", Role.ADMIN).getId();
        cashierId = users.create("camila", "Camila Torres", "camila123", Role.CASHIER).getId();
        users.create("laura", "Laura Gómez", "laura123", Role.WAITER);
        users.create("jorge", "Jorge Ruiz", "jorge123", Role.KITCHEN);
        for (String username : List.of("admin", "camila", "laura", "jorge")) {
            tokens.put(username, tokenOf(username));
        }
        clock.fixAt(NOW);
        jdbcTemplate.update("INSERT INTO category (name) VALUES ('Carta')");
        copa = product("Copa", 18000);
        tabla = product("Tabla", 58000);
        cerveza = product("Cerveza", 9000);
        cashSessionId = jdbcTemplate.queryForObject("""
                INSERT INTO cash_session (status, opening_amount, opened_by, opened_at)
                VALUES ('OPEN', 0, ?, ?) RETURNING id
                """, Long.class, adminId, Timestamp.from(NOW));
    }

    @Test
    @DisplayName("CA1 pedidos, consumo, recaudado y saldo por cobrar con datos mezclados y bordes de mes en Bogotá")
    void ca1IndicatorsWithMixedData() throws Exception {
        long t1 = table(1);
        long t2 = table(2);
        // Dentro de noviembre: el 1 a las 00:00 (Bogotá), uno a mitad de mes y el último segundo del mes.
        order(t1, "DELIVERED", tabla, 1, NOV_START);
        order(t1, "PENDING", copa, 1, "2026-11-10T15:00:00Z");
        order(t2, "CLOSED", cerveza, 2, NOV_END_LAST);
        // Excluidos: cancelado, el último segundo de octubre y el primer instante de diciembre.
        order(t2, "CANCELLED", tabla, 4, "2026-11-10T15:00:00Z");
        order(t1, "READY", copa, 5, OCT_LAST);
        order(t1, "PENDING", copa, 7, DEC_START);
        // Facturas: 30000 y 50000 son de noviembre; las de otro mes no cuentan.
        bill(t1, NOV_START, 30000, "CASH");
        bill(t1, NOV_END_LAST, 50000, "CARD");
        bill(t1, OCT_LAST, 7000, "CASH");
        bill(t1, DEC_START, 9000, "CASH");

        as("admin", get(MONTHLY).param("month", "2026-11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.month").value("2026-11"))
                .andExpect(jsonPath("$.period.from").value("2026-11-01"))
                .andExpect(jsonPath("$.period.to").value("2026-11-30"))
                .andExpect(jsonPath("$.orders").value(3))
                .andExpect(jsonPath("$.consumption").value(94000.0))
                .andExpect(jsonPath("$.collected").value(80000.0))
                .andExpect(jsonPath("$.receivable").value(76000.0));
    }

    @Test
    @DisplayName("CA1 sin parámetros es el mes en curso según el reloj y un mes sin movimiento vale cero")
    void ca1DefaultsToCurrentMonthAndEmptyMonthIsZero() throws Exception {
        order(table(1), "PENDING", copa, 2, "2026-11-15T15:00:00Z");

        as("admin", get(MONTHLY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.month").value("2026-11"))
                .andExpect(jsonPath("$.orders").value(1))
                .andExpect(jsonPath("$.consumption").value(36000.0));

        as("admin", get(MONTHLY).param("month", "2026-10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orders").value(0))
                .andExpect(jsonPath("$.consumption").value(0))
                .andExpect(jsonPath("$.collected").value(0))
                .andExpect(jsonPath("$.receivable").value(0))
                .andExpect(jsonPath("$.topProducts.length()").value(0))
                .andExpect(jsonPath("$.bills.length()").value(0));
    }

    @Test
    @DisplayName("CA1 el top ordena por unidades, valor y nombre, excluye cancelados y otros meses")
    void ca1TopProductsWithTieBreaks() throws Exception {
        long t1 = table(1);
        long alfa = product("Alfa", 18000);
        long zeta = product("Zeta", 18000);
        order(t1, "CLOSED", zeta, 2, NOV_START);
        order(t1, "DELIVERED", alfa, 2, NOV_END_LAST);
        order(t1, "PENDING", cerveza, 1, "2026-11-10T15:00:00Z");
        // Fuera del periodo o cancelados: no suman aunque tengan muchas unidades.
        order(t1, "CLOSED", copa, 50, OCT_LAST);
        order(t1, "CLOSED", copa, 50, DEC_START);
        order(t1, "CANCELLED", copa, 50, "2026-11-10T15:00:00Z");

        // Alfa y Zeta empatan en unidades y valor: gana el nombre; Cerveza queda tercera.
        as("admin", get(MONTHLY).param("month", "2026-11"))
                .andExpect(jsonPath("$.topProducts.length()").value(3))
                .andExpect(jsonPath("$.topProducts[0].name").value("Alfa"))
                .andExpect(jsonPath("$.topProducts[0].units").value(2))
                .andExpect(jsonPath("$.topProducts[0].value").value(36000.0))
                .andExpect(jsonPath("$.topProducts[1].name").value("Zeta"))
                .andExpect(jsonPath("$.topProducts[2].name").value("Cerveza"))
                .andExpect(jsonPath("$.topProducts[2].units").value(1));

        // Tabla empata en unidades con Alfa y Zeta pero vale más: pasa al primer lugar.
        order(t1, "DELIVERED", tabla, 2, "2026-11-12T15:00:00Z");
        as("admin", get(MONTHLY).param("month", "2026-11"))
                .andExpect(jsonPath("$.topProducts[0].name").value("Tabla"))
                .andExpect(jsonPath("$.topProducts[0].value").value(116000.0))
                .andExpect(jsonPath("$.topProducts[1].name").value("Alfa"));
    }

    @Test
    @DisplayName("CA1 el top se limita a 10 productos")
    void ca1TopIsLimitedToTen() throws Exception {
        long t1 = table(1);
        for (int i = 1; i <= 11; i++) {
            order(t1, "CLOSED", product("Producto %02d".formatted(i), 1000), i, "2026-11-10T15:00:00Z");
        }

        as("admin", get(MONTHLY).param("month", "2026-11"))
                .andExpect(jsonPath("$.topProducts.length()").value(10))
                .andExpect(jsonPath("$.topProducts[0].name").value("Producto 11"))
                .andExpect(jsonPath("$.topProducts[9].name").value("Producto 02"));
    }

    @Test
    @DisplayName("CA1 medios de pago: cantidad y total por medio en el periodo, con cero para los que no tuvieron")
    void ca1PaymentMethods() throws Exception {
        long t1 = table(1);
        bill(t1, NOV_START, 30000, "CASH");
        bill(t1, "2026-11-15T15:00:00Z", 20000, "CASH");
        bill(t1, NOV_END_LAST, 50000, "CARD");
        bill(t1, OCT_LAST, 7000, "TRANSFER");
        bill(t1, DEC_START, 9000, "TRANSFER");

        as("admin", get(MONTHLY).param("month", "2026-11"))
                .andExpect(jsonPath("$.paymentMethods.length()").value(5))
                .andExpect(jsonPath("$.paymentMethods[0].paymentMethod").value("CASH"))
                .andExpect(jsonPath("$.paymentMethods[0].bills").value(2))
                .andExpect(jsonPath("$.paymentMethods[0].total").value(50000.0))
                .andExpect(jsonPath("$.paymentMethods[1].paymentMethod").value("TRANSFER"))
                .andExpect(jsonPath("$.paymentMethods[1].bills").value(0))
                .andExpect(jsonPath("$.paymentMethods[1].total").value(0))
                .andExpect(jsonPath("$.paymentMethods[2].paymentMethod").value("CARD"))
                .andExpect(jsonPath("$.paymentMethods[2].bills").value(1))
                .andExpect(jsonPath("$.paymentMethods[2].total").value(50000.0));
    }

    @Test
    @DisplayName("S1/S14 informe: Nequi y Daviplata como medios propios y las TRANSFER históricas en su propio renglón")
    void s1PaymentMethodsIncludeNequiDaviplataAndLegacyTransfer() throws Exception {
        long t1 = table(1);
        bill(t1, "2026-11-10T15:00:00Z", 10000, "NEQUI");
        bill(t1, "2026-11-11T15:00:00Z", 20000, "DAVIPLATA");
        bill(t1, "2026-11-12T15:00:00Z", 30000, "TRANSFER");
        bill(t1, "2026-11-13T15:00:00Z", 40000, "TRANSFER");
        jdbcTemplate.update("UPDATE bill SET legacy_transfer = true WHERE number = 'LC-T-4'");

        as("admin", get(MONTHLY).param("month", "2026-11"))
                .andExpect(jsonPath("$.paymentMethods.length()").value(6))
                .andExpect(jsonPath("$.paymentMethods[1].paymentMethod").value("TRANSFER"))
                .andExpect(jsonPath("$.paymentMethods[1].legacyTransfer").value(false))
                .andExpect(jsonPath("$.paymentMethods[1].total").value(30000.0))
                .andExpect(jsonPath("$.paymentMethods[3].paymentMethod").value("NEQUI"))
                .andExpect(jsonPath("$.paymentMethods[3].total").value(10000.0))
                .andExpect(jsonPath("$.paymentMethods[4].paymentMethod").value("DAVIPLATA"))
                .andExpect(jsonPath("$.paymentMethods[4].total").value(20000.0))
                .andExpect(jsonPath("$.paymentMethods[5].paymentMethod").value("TRANSFER"))
                .andExpect(jsonPath("$.paymentMethods[5].legacyTransfer").value(true))
                .andExpect(jsonPath("$.paymentMethods[5].bills").value(1))
                .andExpect(jsonPath("$.paymentMethods[5].total").value(40000.0))
                .andExpect(jsonPath("$.bills[0].paymentMethod").value("TRANSFER"))
                .andExpect(jsonPath("$.bills[0].legacyTransfer").value(true))
                .andExpect(jsonPath("$.collected").value(100000.0));
    }

    @Test
    @DisplayName("CA2 el detalle lista las facturas del periodo de la más reciente a la más antigua con mesa, cajero y medio")
    void ca2BillDetailIsSortedNewestFirst() throws Exception {
        long t3 = table(3);
        long t4 = table(4);
        bill(t3, NOV_START, 30000, "CASH");
        bill(t4, NOV_END_LAST, 50000, "CARD");
        bill(t3, "2026-11-15T15:00:00Z", 20000, "TRANSFER");
        bill(t3, OCT_LAST, 7000, "CASH");
        bill(t3, DEC_START, 9000, "CASH");

        as("admin", get(MONTHLY).param("month", "2026-11"))
                .andExpect(jsonPath("$.bills.length()").value(3))
                .andExpect(jsonPath("$.bills[0].number").value("LC-T-2"))
                .andExpect(jsonPath("$.bills[0].tableNumber").value(4))
                .andExpect(jsonPath("$.bills[0].cashierName").value("Camila Torres"))
                .andExpect(jsonPath("$.bills[0].paymentMethod").value("CARD"))
                .andExpect(jsonPath("$.bills[0].total").value(50000.0))
                .andExpect(jsonPath("$.bills[0].createdAt").value("2026-12-01T04:59:59Z"))
                .andExpect(jsonPath("$.bills[1].number").value("LC-T-3"))
                .andExpect(jsonPath("$.bills[2].number").value("LC-T-1"));
    }

    @Test
    @DisplayName("CA1 rango libre: from/to reemplazan a month, inclusivos en hora de Bogotá")
    void ca1FreeRangeReplacesMonth() throws Exception {
        long t1 = table(1);
        order(t1, "CLOSED", copa, 1, "2026-11-10T05:00:00Z");
        order(t1, "CLOSED", copa, 1, "2026-11-11T04:59:59Z");
        order(t1, "CLOSED", copa, 1, "2026-11-11T05:00:00Z");
        order(t1, "CLOSED", copa, 1, "2026-11-09T04:59:59Z");
        bill(t1, "2026-11-10T05:00:00Z", 1000, "CASH");
        bill(t1, "2026-11-11T05:00:00Z", 2000, "CASH");

        as("admin", get(MONTHLY).param("month", "2026-01").param("from", "2026-11-10").param("to", "2026-11-10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.month").doesNotExist())
                .andExpect(jsonPath("$.period.from").value("2026-11-10"))
                .andExpect(jsonPath("$.period.to").value("2026-11-10"))
                .andExpect(jsonPath("$.orders").value(2))
                .andExpect(jsonPath("$.consumption").value(36000.0))
                .andExpect(jsonPath("$.collected").value(1000.0))
                .andExpect(jsonPath("$.bills.length()").value(1));

        // 366 días exactos se aceptan.
        as("admin", get(MONTHLY).param("from", "2026-01-01").param("to", "2027-01-01")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("CA1 rango o mes inválidos responden 400: from > to, más de 366 días, un solo extremo y mes mal escrito")
    void ca1InvalidPeriodsAreBadRequests() throws Exception {
        as("admin", get(MONTHLY).param("from", "2026-11-10").param("to", "2026-11-09"))
                .andExpect(status().isBadRequest());
        as("admin", get(MONTHLY).param("from", "2026-01-01").param("to", "2027-01-02"))
                .andExpect(status().isBadRequest());
        as("admin", get(MONTHLY).param("from", "2026-11-01")).andExpect(status().isBadRequest());
        as("admin", get(MONTHLY).param("to", "2026-11-01")).andExpect(status().isBadRequest());
        as("admin", get(MONTHLY).param("month", "2026-13")).andExpect(status().isBadRequest());
        as("admin", get(MONTHLY).param("month", "noviembre")).andExpect(status().isBadRequest());
        as("admin", get(MONTHLY).param("from", "ayer").param("to", "hoy")).andExpect(status().isBadRequest());
        as("admin", get(XLSX).param("from", "2026-11-10").param("to", "2026-11-09"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("CA1 cajero, mesero y preparación reciben 403, sin token 401, en el informe y en el Excel")
    void ca1OnlyAdminCanReadReports() throws Exception {
        for (String path : List.of(MONTHLY, XLSX)) {
            as("camila", get(path)).andExpect(status().isForbidden());
            as("laura", get(path)).andExpect(status().isForbidden());
            as("jorge", get(path)).andExpect(status().isForbidden());
            mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    @DisplayName("CA3 el Excel trae content-type xlsx, nombre informe-la-cava-YYYY-MM.xlsx y las hojas Resumen, Top productos y Detalle")
    void ca3ExcelHasThreeSheetsWithNumericValues() throws Exception {
        long t3 = table(3);
        order(t3, "DELIVERED", tabla, 1, NOV_START);
        order(t3, "PENDING", copa, 2, "2026-11-10T15:00:00Z");
        order(t3, "CLOSED", cerveza, 1, "2026-11-11T15:00:00Z");
        bill(t3, "2026-11-11T15:00:00Z", 9000, "CASH");
        bill(t3, NOV_END_LAST, 50000, "CARD");

        byte[] body = as("admin", get(XLSX).param("month", "2026-11"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .andExpect(header().string("Content-Disposition", containsString("informe-la-cava-2026-11.xlsx")))
                .andReturn().getResponse().getContentAsByteArray();

        try (Workbook book = new XSSFWorkbook(new ByteArrayInputStream(body))) {
            assertThat(book.getNumberOfSheets()).isEqualTo(3);
            assertThat(book.getSheetName(0)).isEqualTo("Resumen");
            assertThat(book.getSheetName(1)).isEqualTo("Top productos");
            assertThat(book.getSheetName(2)).isEqualTo("Detalle");

            Sheet summary = book.getSheet("Resumen");
            assertThat(summary.getRow(3).getCell(0).getStringCellValue()).isEqualTo("Indicador");
            assertThat(summary.getRow(3).getCell(1).getStringCellValue()).isEqualTo("Valor");
            assertThat(summary.getRow(4).getCell(0).getStringCellValue()).isEqualTo("Pedidos");
            assertThat(summary.getRow(4).getCell(1).getNumericCellValue()).isEqualTo(3.0);
            assertThat(summary.getRow(5).getCell(0).getStringCellValue()).isEqualTo("Consumo");
            assertThat(summary.getRow(5).getCell(1).getNumericCellValue()).isEqualTo(103000.0);
            assertThat(summary.getRow(6).getCell(0).getStringCellValue()).isEqualTo("Recaudado");
            assertThat(summary.getRow(6).getCell(1).getNumericCellValue()).isEqualTo(59000.0);
            assertThat(summary.getRow(7).getCell(0).getStringCellValue()).isEqualTo("Saldo por cobrar");
            assertThat(summary.getRow(7).getCell(1).getNumericCellValue()).isEqualTo(94000.0);
            assertThat(summary.getRow(9).getCell(0).getStringCellValue()).isEqualTo("Medio de pago");
            assertThat(summary.getRow(10).getCell(0).getStringCellValue()).isEqualTo("Efectivo");
            assertThat(summary.getRow(10).getCell(1).getNumericCellValue()).isEqualTo(1.0);
            assertThat(summary.getRow(10).getCell(2).getNumericCellValue()).isEqualTo(9000.0);

            Sheet top = book.getSheet("Top productos");
            assertThat(top.getRow(0).getCell(1).getStringCellValue()).isEqualTo("Producto");
            assertThat(top.getRow(0).getCell(2).getStringCellValue()).isEqualTo("Unidades");
            assertThat(top.getRow(0).getCell(3).getStringCellValue()).isEqualTo("Valor");
            assertThat(top.getRow(1).getCell(1).getStringCellValue()).isEqualTo("Copa");
            assertThat(top.getRow(1).getCell(2).getNumericCellValue()).isEqualTo(2.0);
            assertThat(top.getRow(1).getCell(3).getNumericCellValue()).isEqualTo(36000.0);
            assertThat(top.getRow(2).getCell(1).getStringCellValue()).isEqualTo("Tabla");
            assertThat(top.getRow(2).getCell(2).getNumericCellValue()).isEqualTo(1.0);
            assertThat(top.getRow(2).getCell(3).getNumericCellValue()).isEqualTo(58000.0);

            Sheet detail = book.getSheet("Detalle");
            assertThat(detail.getRow(0).getCell(0).getStringCellValue()).isEqualTo("Factura");
            assertThat(detail.getRow(0).getCell(5).getStringCellValue()).isEqualTo("Total");
            // El más reciente primero: la de 50000 (30 de noviembre 23:59 en Bogotá).
            assertThat(detail.getRow(1).getCell(1).getStringCellValue()).isEqualTo("30/11/2026 23:59");
            assertThat(detail.getRow(1).getCell(2).getStringCellValue()).isEqualTo("Mesa 3");
            assertThat(detail.getRow(1).getCell(4).getStringCellValue()).isEqualTo("Datáfono");
            assertThat(detail.getRow(1).getCell(5).getNumericCellValue()).isEqualTo(50000.0);
            assertThat(detail.getRow(2).getCell(5).getNumericCellValue()).isEqualTo(9000.0);
        }
    }

    @Test
    @DisplayName("CA3 el Excel de un rango libre se llama informe-la-cava-DESDE_HASTA.xlsx")
    void ca3FreeRangeFilename() throws Exception {
        as("admin", get(XLSX).param("from", "2026-11-10").param("to", "2026-11-20"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        containsString("informe-la-cava-2026-11-10_2026-11-20.xlsx")));
    }

    private long product(String name, int price) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO product (name, category_id, price, created_at, updated_at)
                VALUES (?, (SELECT id FROM category LIMIT 1), ?, ?, ?) RETURNING id
                """, Long.class, name, price, Timestamp.from(NOW), Timestamp.from(NOW));
    }

    private long table(int number) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO dining_table (number, qr_token, pin, active, token_rotated_at, created_at)
                VALUES (?, ?, '1234', true, ?, ?) RETURNING id
                """, Long.class, number, "qr-" + number, Timestamp.from(NOW), Timestamp.from(NOW));
    }

    /** Pedido con un solo ítem al precio vigente del producto, creado en {@code createdAt}. */
    private void order(long tableId, String status, long productId, int quantity, String createdAt) {
        Long waiter = jdbcTemplate.queryForObject("SELECT id FROM app_user WHERE username = 'laura'", Long.class);
        boolean cancelled = status.equals("CANCELLED");
        Timestamp created = Timestamp.from(Instant.parse(createdAt));
        long orderId = jdbcTemplate.queryForObject("""
                INSERT INTO customer_order (table_id, waiter_id, created_by, status, created_at, cancelled_at,
                                            cancel_reason)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, tableId, waiter, waiter, status, created, cancelled ? created : null,
                cancelled ? "prueba" : null);
        jdbcTemplate.update("""
                INSERT INTO order_item (order_id, product_id, product_name, unit_price, quantity)
                SELECT ?, id, name, price, ? FROM product WHERE id = ?
                """, orderId, quantity, productId);
    }

    private void bill(long tableId, String createdAt, int total, String method) {
        int n = sequence.incrementAndGet();
        boolean cash = method.equals("CASH");
        jdbcTemplate.update("""
                INSERT INTO bill (number, table_id, cash_session_id, cashier_id, payment_method, approval_code,
                                  received_amount, change_amount, total, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, "LC-T-" + n, tableId, cashSessionId, cashierId, method, method.equals("CARD") ? "AP1" : null,
                cash ? total : null, cash ? 0 : null, total, Timestamp.from(Instant.parse(createdAt)));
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
