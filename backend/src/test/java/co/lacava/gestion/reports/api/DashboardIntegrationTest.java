package co.lacava.gestion.reports.api;

import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import co.lacava.gestion.inventory.application.InventoryService;
import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.ObjectMapper;

/**
 * LCV-HU-19: dashboard (D48). El reloj queda el 30 de noviembre a las 23:30 en Bogotá (2026-12-01T04:30Z): "hoy" y
 * "el mes" terminan a los 30 minutos, así los bordes de medianoche de Bogotá (UTC-5) quedan a prueba.
 */
class DashboardIntegrationTest extends IntegrationTest {

    private static final String DASHBOARD = "/api/v1/reports/dashboard";
    private static final Instant NOW = Instant.parse("2026-12-01T04:30:00Z");
    private static final LocalDate TODAY = LocalDate.parse("2026-11-30");

    @Autowired
    private UserService users;

    @Autowired
    private InventoryService inventory;

    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, String> tokens = new HashMap<>();
    private final AtomicInteger sequence = new AtomicInteger();
    private long adminId;
    private long cashSessionId;
    private long copa;
    private long tabla;
    private long cerveza;

    @BeforeEach
    void setUp() throws Exception {
        adminId = users.create("admin", "Administrador", "admin123", Role.ADMIN).getId();
        users.create("camila", "Camila Torres", "camila123", Role.CASHIER);
        users.create("laura", "Laura Gómez", "laura123", Role.WAITER);
        users.create("jorge", "Jorge Ruiz", "jorge123", Role.KITCHEN);
        for (String username : List.of("admin", "camila", "laura", "jorge")) {
            tokens.put(username, tokenOf(username));
        }
        // Los tokens se emiten con el reloj real; luego se fija.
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
    @DisplayName("CA1 ventas de hoy, pedidos activos, mesas ocupadas y por cobrar con datos mezclados")
    void ca1IndicatorsWithMixedData() throws Exception {
        long t1 = table(1, true);
        long t2 = table(2, true);
        long t3 = table(3, true);
        table(4, true);
        long inactive = table(5, false);
        // Facturas: hoy 00:00 y 23:59:59 (Bogotá) cuentan; las 23:59:59 de ayer y las 00:00 de mañana, no.
        bill(t1, "2026-11-30T05:00:00Z", 30000);
        bill(t1, "2026-12-01T04:59:59Z", 50000);
        bill(t1, "2026-11-30T04:59:59Z", 7000);
        bill(t1, "2026-12-01T05:00:00Z", 9000);
        order(t1, "PENDING", copa, 1);
        order(t1, "READY", tabla, 1);
        order(t2, "IN_PREPARATION", cerveza, 2);
        order(t2, "DELIVERED", copa, 1);
        order(t3, "CLOSED", tabla, 3);
        order(t3, "CANCELLED", tabla, 4);
        order(inactive, "PENDING", cerveza, 1);

        as("camila", get(DASHBOARD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.salesToday.total").value(80000.0))
                .andExpect(jsonPath("$.salesToday.bills").value(2))
                .andExpect(jsonPath("$.activeOrders.count").value(4))
                .andExpect(jsonPath("$.activeOrders.ready").value(1))
                .andExpect(jsonPath("$.occupiedTables.occupied").value(2))
                .andExpect(jsonPath("$.occupiedTables.total").value(4))
                .andExpect(jsonPath("$.receivable.total").value(121000.0))
                .andExpect(jsonPath("$.receivable.tables").value(3));
    }

    @Test
    @DisplayName("CA1 una mesa desactivada con pedido abierto suma en por cobrar y no en mesas ocupadas (D48)")
    void ca1InactiveTableCountsAsReceivableNotOccupied() throws Exception {
        table(1, true);
        long inactive = table(2, false);
        order(inactive, "READY", tabla, 1);

        as("camila", get(DASHBOARD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.occupiedTables.occupied").value(0))
                .andExpect(jsonPath("$.occupiedTables.total").value(1))
                .andExpect(jsonPath("$.receivable.total").value(58000.0))
                .andExpect(jsonPath("$.receivable.tables").value(1));
    }

    @Test
    @DisplayName("CA1 sin movimiento todo vale cero y las mesas inactivas no cuentan en el total")
    void ca1EmptyDay() throws Exception {
        table(1, true);
        table(2, false);

        as("camila", get(DASHBOARD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.salesToday.total").value(0))
                .andExpect(jsonPath("$.salesToday.bills").value(0))
                .andExpect(jsonPath("$.activeOrders.count").value(0))
                .andExpect(jsonPath("$.activeOrders.ready").value(0))
                .andExpect(jsonPath("$.occupiedTables.occupied").value(0))
                .andExpect(jsonPath("$.occupiedTables.total").value(1))
                .andExpect(jsonPath("$.receivable.total").value(0))
                .andExpect(jsonPath("$.receivable.tables").value(0));
    }

    @Test
    @DisplayName("CA3 el dashboard incluye el estado de las mesas por número")
    void ca3TableStates() throws Exception {
        long occupied = table(1, true);
        table(2, true);
        order(occupied, "READY", copa, 1);

        as("camila", get(DASHBOARD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tables[0].number").value(1))
                .andExpect(jsonPath("$.tables[0].status").value("OCCUPIED"))
                .andExpect(jsonPath("$.tables[0].stage").value("READY"))
                .andExpect(jsonPath("$.tables[1].number").value(2))
                .andExpect(jsonPath("$.tables[1].status").value("FREE"));
    }

    @Test
    @DisplayName("CA3 el dashboard incluye los seis pedidos más recientes")
    void ca3RecentActivity() throws Exception {
        long t1 = table(1, true);
        for (int i = 0; i < 7; i++) {
            order(t1, "PENDING", copa, 1);
        }

        as("camila", get(DASHBOARD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activity.length()").value(6))
                .andExpect(jsonPath("$.activity[0].tableNumber").value(1))
                .andExpect(jsonPath("$.activity[0].waiterName").value("Laura Gómez"))
                .andExpect(jsonPath("$.activity[0].status").value("PENDING"));
    }

    @Test
    @DisplayName("CA2 el cajero no recibe los campos del Administrador y el Administrador sí")
    void ca2CashierDoesNotGetAdminFields() throws Exception {
        as("camila", get(DASHBOARD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", not(hasKey("admin"))))
                .andExpect(jsonPath("$.salesToday").exists());

        as("admin", get(DASHBOARD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.admin").exists())
                .andExpect(jsonPath("$.admin.outOfStock").value(3))
                .andExpect(jsonPath("$.salesToday").exists());
    }

    @Test
    @DisplayName("CA2 el producto más vendido del mes desempata por valor y luego por nombre, y respeta los bordes del mes")
    void ca2TopProductOfMonthWithTieBreaks() throws Exception {
        long t1 = table(1, true);
        long alfa = product("Alfa", 18000);
        long zeta = product("Zeta", 18000);
        // Dentro del mes (Bogotá): el 1 de noviembre 00:00 y el 30 a las 23:59:59.
        long first = bill(t1, "2026-11-01T05:00:00Z", 0);
        long last = bill(t1, "2026-12-01T04:59:59Z", 0);
        // Fuera del mes: 31 de octubre 23:59:59 y 1 de diciembre 00:00, con muchas unidades.
        long october = bill(t1, "2026-11-01T04:59:59Z", 0);
        long december = bill(t1, "2026-12-01T05:00:00Z", 0);
        line(october, copa, 50);
        line(december, copa, 50);
        // Zeta y Alfa empatan en unidades y valor: gana el nombre. Tabla empata en unidades pero vale más.
        line(first, zeta, 2);
        line(last, alfa, 2);
        line(first, cerveza, 1);

        as("admin", get(DASHBOARD))
                .andExpect(jsonPath("$.admin.topProduct.name").value("Alfa"))
                .andExpect(jsonPath("$.admin.topProduct.units").value(2))
                .andExpect(jsonPath("$.admin.topProduct.value").value(36000.0));

        line(last, tabla, 2);
        as("admin", get(DASHBOARD))
                .andExpect(jsonPath("$.admin.topProduct.name").value("Tabla"))
                .andExpect(jsonPath("$.admin.topProduct.units").value(2))
                .andExpect(jsonPath("$.admin.topProduct.value").value(116000.0));

        line(first, copa, 3);
        as("admin", get(DASHBOARD))
                .andExpect(jsonPath("$.admin.topProduct.name").value("Copa"))
                .andExpect(jsonPath("$.admin.topProduct.units").value(3));
    }

    @Test
    @DisplayName("CA2 un mes sin ventas devuelve topProduct null aunque haya ventas de otros meses")
    void ca2MonthWithoutSalesHasNullTop() throws Exception {
        long t1 = table(1, true);
        line(bill(t1, "2026-11-01T04:59:59Z", 0), copa, 4);

        as("admin", get(DASHBOARD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.admin.topProduct").value(nullValue()))
                .andExpect(jsonPath("$.admin", hasKey("topProduct")));
    }

    @Test
    @DisplayName("CA2 las alertas de inventario coinciden con el resumen de inventario")
    void ca2AlertsMatchInventorySummary() throws Exception {
        product("Agotado", 5000);
        long porVencer = product("Por vencer", 5000);
        long vencido = product("Vencido", 5000);
        long sano = product("Sano", 5000);
        inventory.receiveLot(porVencer, 5, TODAY.plusDays(2), null, adminId);
        inventory.receiveLot(sano, 10, TODAY.plusDays(30), null, adminId);
        jdbcTemplate.update("""
                INSERT INTO stock_lot (product_id, quantity_received, quantity_available, expires_on, received_at,
                                       created_by)
                VALUES (?, 3, 3, ?, ?, ?)
                """, vencido, TODAY.minusDays(1), Timestamp.from(NOW), adminId);

        String summary = as("admin", get("/api/v1/inventory/summary")).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString();
        var node = json.readTree(summary);
        // Con los datos de arriba: Agotado y Vencido sin existencia vigente (hay 3 más: Copa, Tabla y Cerveza).
        as("admin", get(DASHBOARD))
                .andExpect(jsonPath("$.admin.outOfStock").value(node.get("outOfStock").asLong()))
                .andExpect(jsonPath("$.admin.expiring").value(node.get("expiring").asLong()))
                .andExpect(jsonPath("$.admin.outOfStock").value(5))
                .andExpect(jsonPath("$.admin.expiring").value(1))
                .andExpect(jsonPath("$.admin.expired").value(1));
    }

    @Test
    @DisplayName("CA1 mesero y preparación reciben 403 y sin token 401")
    void ca1WaiterAndKitchenAreForbidden() throws Exception {
        as("laura", get(DASHBOARD)).andExpect(status().isForbidden());
        as("jorge", get(DASHBOARD)).andExpect(status().isForbidden());
        mockMvc.perform(get(DASHBOARD)).andExpect(status().isUnauthorized());
    }

    private long product(String name, int price) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO product (name, category_id, price, created_at, updated_at)
                VALUES (?, (SELECT id FROM category LIMIT 1), ?, ?, ?) RETURNING id
                """, Long.class, name, price, Timestamp.from(NOW), Timestamp.from(NOW));
    }

    private long table(int number, boolean active) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO dining_table (number, qr_token, pin, active, token_rotated_at, created_at)
                VALUES (?, ?, '1234', ?, ?, ?) RETURNING id
                """, Long.class, number, "qr-" + number, active, Timestamp.from(NOW), Timestamp.from(NOW));
    }

    /** Pedido con un solo ítem al precio vigente del producto. */
    private void order(long tableId, String status, long productId, int quantity) {
        Long waiter = jdbcTemplate.queryForObject("SELECT id FROM app_user WHERE username = 'laura'", Long.class);
        boolean cancelled = status.equals("CANCELLED");
        long orderId = jdbcTemplate.queryForObject("""
                INSERT INTO customer_order (table_id, waiter_id, created_by, status, created_at, cancelled_at,
                                            cancel_reason)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, tableId, waiter, waiter, status, Timestamp.from(NOW),
                cancelled ? Timestamp.from(NOW) : null, cancelled ? "prueba" : null);
        jdbcTemplate.update("""
                INSERT INTO order_item (order_id, product_id, product_name, unit_price, quantity)
                SELECT ?, id, name, price, ? FROM product WHERE id = ?
                """, orderId, quantity, productId);
    }

    private long bill(long tableId, String createdAt, int total) {
        int n = sequence.incrementAndGet();
        return jdbcTemplate.queryForObject("""
                INSERT INTO bill (number, table_id, cash_session_id, cashier_id, payment_method, total, created_at)
                VALUES (?, ?, ?, ?, 'TRANSFER', ?, ?) RETURNING id
                """, Long.class, "LC-T-" + n, tableId, cashSessionId, adminId, Math.max(total, 1),
                Timestamp.from(Instant.parse(createdAt)));
    }

    private void line(long billId, long productId, int quantity) {
        jdbcTemplate.update("""
                INSERT INTO bill_line (bill_id, product_id, product_name, unit_price, quantity, subtotal)
                SELECT ?, id, name, price, ?, price * ? FROM product WHERE id = ?
                """, billId, quantity, quantity, productId);
    }

    private ResultActions as(String username, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
            throws Exception {
        return mockMvc.perform(request.header("Authorization", "Bearer " + tokens.get(username)));
    }

    private String tokenOf(String username) throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", username + "123"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("token").asString();
    }
}
