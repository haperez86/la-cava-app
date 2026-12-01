package co.lacava.gestion.billing.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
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
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import co.lacava.gestion.billing.application.BillingService;
import co.lacava.gestion.billing.infrastructure.BillLineRepository;
import co.lacava.gestion.cash.application.CashService;
import co.lacava.gestion.inventory.application.InventoryService;
import co.lacava.gestion.orders.application.OrderService;
import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.ObjectMapper;

/** LCV-HU-17: cuentas por cobrar y cobro de la cuenta de la mesa (D46); completa CA2 de HU-16. */
class BillingIntegrationTest extends IntegrationTest {

    private static final String BILLING = "/api/v1/billing";
    private static final String OPEN_ACCOUNTS = BILLING + "/open-accounts";
    private static final String ORDERS = "/api/v1/orders";
    private static final String TABLES = "/api/v1/tables";
    private static final String CASH = "/api/v1/cash";
    // 2027-01-01 04:30 UTC es 2026-12-31 23:30 en Bogotá: el año del número sale de la hora de Bogotá.
    private static final Instant NOW = Instant.parse("2027-01-01T04:30:00Z");
    private static final LocalDate EXPIRES = LocalDate.parse("2030-01-01");

    @Autowired
    private UserService users;

    @Autowired
    private InventoryService inventory;

    @MockitoSpyBean
    private BillLineRepository billLineRepository;

    @MockitoSpyBean
    private OrderService orderService;

    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, String> tokens = new HashMap<>();
    private long adminId;
    private long lauraId;
    private long wine;
    private long board;

    @BeforeEach
    void setUp() throws Exception {
        adminId = users.create("admin", "Administrador", "admin123", Role.ADMIN).getId();
        users.create("camila", "Camila Torres", "camila123", Role.CASHIER);
        lauraId = users.create("laura", "Laura Gómez", "laura123", Role.WAITER).getId();
        users.create("jorge", "Jorge Ruiz", "jorge123", Role.KITCHEN);
        for (String username : List.of("admin", "camila", "laura", "jorge")) {
            tokens.put(username, tokenOf(username));
        }
        wine = product("Copa de vino tinto", 18000);
        board = product("Tabla La Cava", 58000);
        inventory.receiveLot(wine, 100, EXPIRES, null, adminId);
        inventory.receiveLot(board, 100, EXPIRES, null, adminId);
        clock.fixAt(NOW);
    }

    @Test
    @DisplayName("CA1 sin turno de caja abierto el cobro responde 409 y no cambia nada")
    void ca1NoOpenShiftCannotPay() throws Exception {
        long table = createTable(1);
        createOrder(table, wine, 2);

        as("camila", post(pay(table)), cash(36000))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(CashService.NO_OPEN));

        assertThat(count("SELECT count(*) FROM bill")).isZero();
        assertThat(count("SELECT count(*) FROM customer_order WHERE status = 'PENDING'")).isEqualTo(1);
    }

    @Test
    @DisplayName("CA2 open-accounts consolida ítems por producto y precio, suma el total y cuenta los pedidos sin entregar")
    void ca2OpenAccountsConsolidated() throws Exception {
        long table1 = createTable(1);
        long table2 = createTable(2);
        createTable(3);
        long first = createOrder(table1, wine, 2);
        createOrder(table1, wine, 1);
        createOrder(table1, board, 1);
        createOrder(table2, board, 2);
        jdbcTemplate.update("UPDATE customer_order SET status = 'DELIVERED' WHERE id = ?", first);
        // Un pedido cancelado o cerrado no forma parte de la cuenta.
        long cancelled = createOrder(table2, wine, 5);
        jdbcTemplate.update("UPDATE customer_order SET status = 'CANCELLED', cancel_reason = 'x', "
                + "cancelled_at = now() WHERE id = ?", cancelled);

        as("camila", get(OPEN_ACCOUNTS), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].tableNumber").value(1))
                .andExpect(jsonPath("$[0].orderCount").value(3))
                .andExpect(jsonPath("$[0].undeliveredOrders").value(2))
                .andExpect(jsonPath("$[0].items", hasSize(2)))
                .andExpect(jsonPath("$[0].items[0].productName").value("Copa de vino tinto"))
                .andExpect(jsonPath("$[0].items[0].quantity").value(3))
                .andExpect(jsonPath("$[0].items[0].unitPrice").value(18000.0))
                .andExpect(jsonPath("$[0].items[0].subtotal").value(54000.0))
                .andExpect(jsonPath("$[0].items[1].quantity").value(1))
                .andExpect(jsonPath("$[0].total").value(112000.0))
                .andExpect(jsonPath("$[1].tableNumber").value(2))
                .andExpect(jsonPath("$[1].undeliveredOrders").value(1))
                .andExpect(jsonPath("$[1].total").value(116000.0));
    }

    @Test
    @DisplayName("HU-33 CA5 aprobación del datáfono hasta 40 caracteres y documento hasta 20; más → 422")
    void hu33Ca5FieldLimits() throws Exception {
        long table = createTable(1);
        createOrder(table, wine, 2);
        open(100000);

        as("camila", post(pay(table)), Map.of("paymentMethod", "CARD", "approvalCode", "A".repeat(41)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("approvalCode"))
                .andExpect(jsonPath("$.errors[0].message").value(BillingService.APPROVAL_TOO_LONG));
        as("camila", post(pay(table)), Map.of("paymentMethod", "TRANSFER", "transferReference", "TRF-1", "customerDoc", "1".repeat(21)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("customerDoc"))
                .andExpect(jsonPath("$.errors[0].message").value(BillingService.DOC_TOO_LONG));
        assertThat(count("SELECT count(*) FROM bill")).isZero();

        as("camila", post(pay(table)), Map.of("paymentMethod", "CARD", "approvalCode", "A".repeat(40),
                "customerDoc", "1".repeat(20)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.approvalCode").value("A".repeat(40)))
                .andExpect(jsonPath("$.customerDoc").value("1".repeat(20)));
    }

    @Test
    @DisplayName("CA3 efectivo con recibido menor al total, datáfono sin aprobación y más de 2 decimales → 422 y nada se guarda")
    void ca3PaymentValidations() throws Exception {
        long table = createTable(1);
        createOrder(table, wine, 2);
        open(100000);

        as("camila", post(pay(table)), cash(35999.99))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("receivedAmount"))
                .andExpect(jsonPath("$.errors[0].message").value(BillingService.RECEIVED_BELOW_TOTAL));
        as("camila", post(pay(table)), Map.of("paymentMethod", "CASH"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("receivedAmount"));
        as("camila", post(pay(table)), cash(36000.001))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("receivedAmount"))
                .andExpect(jsonPath("$.errors[0].message").value(BillingService.AMOUNT_DECIMALS));
        as("camila", post(pay(table)), Map.of("paymentMethod", "CARD", "approvalCode", "   "))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("approvalCode"));
        as("camila", post(pay(table)), Map.of("paymentMethod", "CARD"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("approvalCode"));
        as("camila", post(pay(table)), Map.of("paymentMethod", "TRANSFER", "transferReference", "TRF-1", "customerEmail", "no-es-correo"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("customerEmail"));
        as("camila", post(pay(table)), new HashMap<String, Object>())
                .andExpect(status().isBadRequest());

        assertThat(count("SELECT count(*) FROM bill")).isZero();
        assertThat(count("SELECT count(*) FROM customer_order WHERE status = 'PENDING'")).isEqualTo(1);
    }

    @Test
    @DisplayName("CA4 cobra con número LC-<año Bogotá>-00001 y siguiente, líneas consolidadas, pedidos CLOSED con closed_at, mesa FREE y vuelto")
    void ca4PaysAndClosesEverything() throws Exception {
        long table1 = createTable(1);
        long table2 = createTable(2);
        open(100000);
        long o1 = createOrder(table1, wine, 2);
        long o2 = createOrder(table1, wine, 1);
        long o3 = createOrder(table1, board, 1);
        jdbcTemplate.update("UPDATE customer_order SET status = 'READY' WHERE id = ?", o2);
        createOrder(table2, board, 1);

        as("camila", post(pay(table1)), Map.of("paymentMethod", "CASH", "receivedAmount", 120000.50,
                "customerName", "  Ana Pérez ", "customerDoc", "123", "customerEmail", "ana@correo.co"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.number").value("LC-2026-00001"))
                .andExpect(jsonPath("$.paymentMethod").value("CASH"))
                .andExpect(jsonPath("$.total").value(112000.0))
                .andExpect(jsonPath("$.receivedAmount").value(120000.5))
                .andExpect(jsonPath("$.changeAmount").value(8000.5))
                .andExpect(jsonPath("$.customerName").value("Ana Pérez"))
                .andExpect(jsonPath("$.cashierName").value("Camila Torres"))
                .andExpect(jsonPath("$.tableNumber").value(1))
                .andExpect(jsonPath("$.lines", hasSize(2)))
                .andExpect(jsonPath("$.lines[0].productName").value("Copa de vino tinto"))
                .andExpect(jsonPath("$.lines[0].quantity").value(3))
                .andExpect(jsonPath("$.lines[0].subtotal").value(54000.0))
                .andExpect(jsonPath("$.lines[1].subtotal").value(58000.0));

        List<Map<String, Object>> lines = jdbcTemplate.queryForList(
                "SELECT product_name, unit_price, quantity, subtotal FROM bill_line ORDER BY id");
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0)).containsEntry("product_name", "Copa de vino tinto").containsEntry("quantity", 3);
        Long billId = jdbcTemplate.queryForObject("SELECT id FROM bill WHERE number = 'LC-2026-00001'", Long.class);
        for (long orderId : new long[] { o1, o2, o3 }) {
            Map<String, Object> row = jdbcTemplate.queryForMap(
                    "SELECT status, closed_at, bill_id FROM customer_order WHERE id = ?", orderId);
            assertThat(row.get("status")).isEqualTo("CLOSED");
            assertThat(((java.sql.Timestamp) row.get("closed_at")).toInstant()).isEqualTo(NOW);
            assertThat(((Number) row.get("bill_id")).longValue()).isEqualTo(billId);
        }
        // La mesa cobrada queda disponible; la otra sigue ocupada y su cuenta no se tocó.
        as("camila", get(TABLES), null)
                .andExpect(jsonPath("$[0].number").value(1))
                .andExpect(jsonPath("$[0].status").value("FREE"))
                .andExpect(jsonPath("$[1].status").value("OCCUPIED"));
        as("camila", get(OPEN_ACCOUNTS), null).andExpect(jsonPath("$", hasSize(1)));

        // Siguiente factura: consecutivo 00002, con datáfono (sin vuelto).
        as("camila", post(pay(table2)), Map.of("paymentMethod", "CARD", "approvalCode", "A-123"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.number").value("LC-2026-00002"))
                .andExpect(jsonPath("$.approvalCode").value("A-123"))
                .andExpect(jsonPath("$.receivedAmount").value(nullValue()))
                .andExpect(jsonPath("$.changeAmount").value(nullValue()));
        clock.fixAt(Instant.parse("2027-01-01T06:00:00Z"));
        long table3 = createTable(3);
        createOrder(table3, wine, 1);
        as("admin", post(pay(table3)), Map.of("paymentMethod", "TRANSFER", "transferReference", "TRF-3"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.number").value("LC-2027-00003"));
    }

    @Test
    @DisplayName("CA4 si falla el guardado de las líneas se deshace todo: factura, pedidos y mesa quedan como estaban")
    void ca4RollsBackEverythingOnFailure() throws Exception {
        long table = createTable(1);
        open(1000);
        long orderId = createOrder(table, wine, 2);
        doThrow(new IllegalStateException("fallo simulado")).when(billLineRepository).saveAll(anyList());

        as("camila", post(pay(table)), cash(40000)).andExpect(status().isInternalServerError());

        assertThat(count("SELECT count(*) FROM bill")).isZero();
        assertThat(count("SELECT count(*) FROM bill_line")).isZero();
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT status, closed_at, bill_id FROM customer_order WHERE id = ?", orderId);
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(row.get("closed_at")).isNull();
        assertThat(row.get("bill_id")).isNull();
        as("camila", get(TABLES), null).andExpect(jsonPath("$[0].status").value("OCCUPIED"));
    }

    @Test
    @DisplayName("CA4 una mesa sin pedidos abiertos responde 409")
    void ca4TableWithoutOpenOrdersIs409() throws Exception {
        long table = createTable(1);
        open(1000);

        as("camila", post(pay(table)), cash(1000))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(BillingService.NO_ORDERS));
        as("camila", post(pay(9999)), cash(1000)).andExpect(status().isConflict());
        assertThat(count("SELECT count(*) FROM bill")).isZero();
    }

    @Test
    @DisplayName("CA4 dos cobros simultáneos de la misma mesa: uno 201 y otro 409, una sola factura")
    void ca4ConcurrentPaymentsOnlyOneWins() throws Exception {
        long table = createTable(1);
        open(1000);
        createOrder(table, wine, 2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (String user : new String[] { "camila", "admin" }) {
                results.add(pool.submit(() -> {
                    start.await();
                    return as(user, post(pay(table)), cash(36000)).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get(30, TimeUnit.SECONDS));
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("SELECT count(*) FROM bill")).isEqualTo(1);
    }

    @Test
    @DisplayName("CA4 un pedido creado durante el cobro espera el bloqueo de la mesa, queda abierto, sin factura, y fuera de líneas y total")
    void ca4OrderCreatedAfterLockStaysOpen() throws Exception {
        long table = createTable(1);
        open(1000);
        long locked = createOrder(table, wine, 2);
        AtomicReference<Future<Long>> lateCreate = new AtomicReference<>();
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            doAnswer(invocation -> {
                // Entre el bloqueo de pedidos y su cierre, otra transacción intenta crear un pedido en la misma mesa: queda
                // esperando el bloqueo de la mesa (Fase 1) y entra, ya fuera de la factura, cuando el cobro confirma.
                lateCreate.set(pool.submit(() -> createOrder(table, board, 1)));
                return invocation.callRealMethod();
            }).when(orderService).closeOrders(anyList(), org.mockito.ArgumentMatchers.anyLong());

            as("camila", post(pay(table)), cash(36000))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.total").value(36000.0))
                    .andExpect(jsonPath("$.lines", hasSize(1)));
        } catch (Throwable failure) {
            pool.shutdownNow();
            throw failure;
        }

        long[] late;
        try {
            late = new long[] { lateCreate.get().get(30, TimeUnit.SECONDS) };
        } finally {
            pool.shutdownNow();
        }
        assertThat(late[0]).isNotZero();
        assertThat(count("SELECT count(*) FROM customer_order WHERE id = " + locked
                + " AND status = 'CLOSED' AND bill_id IS NOT NULL")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM customer_order WHERE id = " + late[0]
                + " AND status = 'PENDING' AND bill_id IS NULL")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM bill_line")).isEqualTo(1);
    }

    @Test
    @DisplayName("HU-16 CA2 el efectivo esperado suma solo las facturas en efectivo del turno")
    void hu16Ca2ExpectedCashCountsOnlyCashBills() throws Exception {
        open(100000);
        long t1 = createTable(1);
        long t2 = createTable(2);
        long t3 = createTable(3);
        createOrder(t1, wine, 2);
        createOrder(t2, board, 1);
        createOrder(t3, wine, 1);

        as("camila", post(pay(t1)), cash(40000)).andExpect(status().isCreated());
        as("camila", post(pay(t2)), Map.of("paymentMethod", "CARD", "approvalCode", "99"))
                .andExpect(status().isCreated());
        as("camila", post(pay(t3)), Map.of("paymentMethod", "TRANSFER", "transferReference", "TRF-9"))
                .andExpect(status().isCreated());

        as("camila", get(CASH + "/current"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cashSales").value(36000.0))
                .andExpect(jsonPath("$.expectedCash").value(136000.0));
    }

    @Test
    @DisplayName("HU-18 CA3 la lista usa hoy por defecto en hora de Bogotá (borde de medianoche) y filtra por from/to, la más reciente primero")
    void hu18Ca3ListDefaultsToTodayInBogota() throws Exception {
        open(1000);
        long t1 = createTable(1);
        long t2 = createTable(2);
        long t3 = createTable(3);
        // 23:59:59 del 31-dic en Bogotá (04:59:59Z) y 00:00:00 del 1-ene (05:00:00Z).
        clock.fixAt(Instant.parse("2027-01-01T04:59:59Z"));
        createOrder(t1, wine, 1);
        as("camila", post(pay(t1)), cash(18000)).andExpect(status().isCreated());
        clock.fixAt(Instant.parse("2027-01-01T05:00:00Z"));
        createOrder(t2, board, 1);
        as("camila", post(pay(t2)), cash(58000)).andExpect(status().isCreated());
        clock.fixAt(Instant.parse("2027-01-01T20:00:00Z"));
        createOrder(t3, wine, 2);
        as("admin", post(pay(t3)), Map.of("paymentMethod", "CARD", "approvalCode", "77"))
                .andExpect(status().isCreated());

        as("camila", get(BILLING + "/bills"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].number").value("LC-2027-00003"))
                .andExpect(jsonPath("$[0].tableNumber").value(3))
                .andExpect(jsonPath("$[0].paymentMethod").value("CARD"))
                .andExpect(jsonPath("$[0].total").value(36000.0))
                .andExpect(jsonPath("$[0].cashierName").value("Administrador"))
                .andExpect(jsonPath("$[1].number").value("LC-2027-00002"));
        as("camila", get(BILLING + "/bills?from=2026-12-31&to=2026-12-31"), null)
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].number").value("LC-2026-00001"));
        as("camila", get(BILLING + "/bills?from=2026-12-31"), null)
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[2].number").value("LC-2026-00001"));
        as("camila", get(BILLING + "/bills?to=2026-12-31"), null)
                .andExpect(jsonPath("$", hasSize(1)));
        as("camila", get(BILLING + "/bills?from=2027-01-02&to=2027-01-01"), null)
                .andExpect(status().isBadRequest());
        clock.fixAt(Instant.parse("2027-01-02T05:00:00Z"));
        as("camila", get(BILLING + "/bills"), null).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("HU-18 CA2 el detalle trae número, fecha, mesa, meseros, cajero, cliente, líneas, total, medio de pago, recibido, vueltas y datos del negocio")
    void hu18Ca2DetailHasEverythingToPrint() throws Exception {
        long andresId = users.create("andres", "Andrés Rojas", "andres123", Role.WAITER).getId();
        open(1000);
        long table = createTable(4);
        createOrder(table, wine, 2);
        createOrder(table, board, 1, andresId);
        createOrder(table, wine, 1, andresId);
        as("camila", post(pay(table)), Map.of("paymentMethod", "CASH", "receivedAmount", 120000,
                "customerName", "Ana Pérez", "customerDoc", "123", "customerEmail", "ana@correo.co"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.waiterNames[0]").value("Laura Gómez"))
                .andExpect(jsonPath("$.business.name").value("LA CAVA"));

        as("camila", get(BILLING + "/bills/LC-2026-00001"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.number").value("LC-2026-00001"))
                .andExpect(jsonPath("$.createdAt").value("2027-01-01T04:30:00Z"))
                .andExpect(jsonPath("$.tableNumber").value(4))
                .andExpect(jsonPath("$.waiterNames", hasSize(2)))
                .andExpect(jsonPath("$.waiterNames[0]").value("Laura Gómez"))
                .andExpect(jsonPath("$.waiterNames[1]").value("Andrés Rojas"))
                .andExpect(jsonPath("$.cashierName").value("Camila Torres"))
                .andExpect(jsonPath("$.customerName").value("Ana Pérez"))
                .andExpect(jsonPath("$.customerDoc").value("123"))
                .andExpect(jsonPath("$.customerEmail").value("ana@correo.co"))
                .andExpect(jsonPath("$.lines", hasSize(2)))
                .andExpect(jsonPath("$.lines[0].productName").value("Copa de vino tinto"))
                .andExpect(jsonPath("$.lines[0].unitPrice").value(18000.0))
                .andExpect(jsonPath("$.lines[0].quantity").value(3))
                .andExpect(jsonPath("$.lines[0].subtotal").value(54000.0))
                .andExpect(jsonPath("$.lines[1].productName").value("Tabla La Cava"))
                .andExpect(jsonPath("$.total").value(112000.0))
                .andExpect(jsonPath("$.paymentMethod").value("CASH"))
                .andExpect(jsonPath("$.approvalCode").value(nullValue()))
                .andExpect(jsonPath("$.receivedAmount").value(120000.0))
                .andExpect(jsonPath("$.changeAmount").value(8000.0))
                .andExpect(jsonPath("$.business.name").value("LA CAVA"))
                .andExpect(jsonPath("$.business.nit").value("900.000.000-0 (demo)"))
                .andExpect(jsonPath("$.business.address").value("Dirección del local"))
                .andExpect(jsonPath("$.business.phone").value("Teléfono del local"));
    }

    @Test
    @DisplayName("HU-18 CA3 una factura inexistente responde 404")
    void hu18Ca3UnknownBillIs404() throws Exception {
        as("camila", get(BILLING + "/bills/LC-2026-99999"), null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value(BillingService.BILL_NOT_FOUND));
    }

    @Test
    @DisplayName("HU-18 Mesero y Preparación reciben 403 en la lista y el detalle de facturas")
    void hu18WaiterAndKitchenAreForbiddenOnBills() throws Exception {
        for (String user : List.of("laura", "jorge")) {
            as(user, get(BILLING + "/bills"), null).andExpect(status().isForbidden());
            as(user, get(BILLING + "/bills/LC-2026-00001"), null).andExpect(status().isForbidden());
        }
    }

    @Test
    @DisplayName("Mesero y Preparación reciben 403 en open-accounts y en pay")
    void waiterAndKitchenAreForbidden() throws Exception {
        long table = createTable(1);
        open(1000);
        createOrder(table, wine, 1);
        for (String user : List.of("laura", "jorge")) {
            as(user, get(OPEN_ACCOUNTS), null).andExpect(status().isForbidden());
            as(user, post(pay(table)), cash(18000)).andExpect(status().isForbidden());
        }
        assertThat(count("SELECT count(*) FROM bill")).isZero();
    }

    @Test
    @DisplayName("HU-32 CA1 por transferencia la referencia es obligatoria (422 en transferReference) y queda en la factura")
    void hu32Ca1TransferReferenceRequiredAndStored() throws Exception {
        long table = createTable(1);
        open(100000);
        createOrder(table, wine, 1);

        as("camila", post(pay(table)), Map.of("paymentMethod", "TRANSFER"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("transferReference"))
                .andExpect(jsonPath("$.errors[0].message").value(BillingService.TRANSFER_REFERENCE_REQUIRED));
        as("camila", post(pay(table)), Map.of("paymentMethod", "TRANSFER", "transferReference", "   "))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("transferReference"));
        as("camila", post(pay(table)), Map.of("paymentMethod", "TRANSFER", "transferReference", "T".repeat(41)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("transferReference"))
                .andExpect(jsonPath("$.errors[0].message").value(BillingService.TRANSFER_REFERENCE_TOO_LONG));
        assertThat(count("SELECT count(*) FROM bill")).isZero();

        as("camila", post(pay(table)), Map.of("paymentMethod", "TRANSFER", "transferReference", "  TRF-20261231-77 "))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentMethod").value("TRANSFER"))
                .andExpect(jsonPath("$.transferReference").value("TRF-20261231-77"));
        assertThat(jdbcTemplate.queryForObject("SELECT transfer_reference FROM bill", String.class))
                .isEqualTo("TRF-20261231-77");
        as("camila", get(BILLING + "/bills/LC-2026-00001"), null)
                .andExpect(jsonPath("$.transferReference").value("TRF-20261231-77"));
    }

    @Test
    @DisplayName("HU-32 CA1 la referencia solo aplica a transferencias: con efectivo o datáfono se ignora")
    void hu32Ca1ReferenceIgnoredForOtherMethods() throws Exception {
        long table = createTable(1);
        open(100000);
        createOrder(table, wine, 1);

        as("camila", post(pay(table)), Map.of("paymentMethod", "CARD", "approvalCode", "A-1",
                "transferReference", "TRF-X"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.transferReference").value(nullValue()));
    }

    @Test
    @DisplayName("S1 cobro con NEQUI: 201, referencia obligatoria (422 sin ella), sin código de aprobación y sin marca histórica")
    void s1NequiPaymentRequiresReference() throws Exception {
        long table = createTable(1);
        open(100000);
        createOrder(table, wine, 1);

        as("camila", post(pay(table)), Map.of("paymentMethod", "NEQUI"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("transferReference"))
                .andExpect(jsonPath("$.errors[0].message").value("Indica la referencia del pago de Nequi."));
        as("camila", post(pay(table)), Map.of("paymentMethod", "NEQUI", "transferReference", "N".repeat(41)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].message").value(BillingService.TRANSFER_REFERENCE_TOO_LONG));
        assertThat(count("SELECT count(*) FROM bill")).isZero();

        as("camila", post(pay(table)), Map.of("paymentMethod", "NEQUI", "transferReference", " NQ-123 ",
                "approvalCode", "IGNORADO"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentMethod").value("NEQUI"))
                .andExpect(jsonPath("$.legacyTransfer").value(false))
                .andExpect(jsonPath("$.transferReference").value("NQ-123"))
                .andExpect(jsonPath("$.approvalCode").value(nullValue()))
                .andExpect(jsonPath("$.receivedAmount").value(nullValue()));
        assertThat(jdbcTemplate.queryForObject("SELECT payment_method || ':' || legacy_transfer FROM bill",
                String.class)).isEqualTo("NEQUI:false");
    }

    @Test
    @DisplayName("S1 cobro con DAVIPLATA: 201, referencia obligatoria (422 sin ella) y queda en la factura y en el listado")
    void s1DaviplataPayment() throws Exception {
        long table = createTable(1);
        open(100000);
        createOrder(table, wine, 1);

        as("camila", post(pay(table)), Map.of("paymentMethod", "DAVIPLATA", "transferReference", "  "))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("transferReference"))
                .andExpect(jsonPath("$.errors[0].message").value("Indica la referencia del pago de Daviplata."));

        as("camila", post(pay(table)), Map.of("paymentMethod", "DAVIPLATA", "transferReference", "DV-9"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentMethod").value("DAVIPLATA"))
                .andExpect(jsonPath("$.legacyTransfer").value(false))
                .andExpect(jsonPath("$.transferReference").value("DV-9"));
        as("camila", get(BILLING + "/bills/LC-2026-00001"), null)
                .andExpect(jsonPath("$.paymentMethod").value("DAVIPLATA"))
                .andExpect(jsonPath("$.legacyTransfer").value(false));
        as("camila", get(BILLING + "/bills"), null)
                .andExpect(jsonPath("$[0].paymentMethod").value("DAVIPLATA"))
                .andExpect(jsonPath("$[0].legacyTransfer").value(false));
    }

    @Test
    @DisplayName("S14 un TRANSFER nuevo sigue funcionando y no lleva la marca histórica; la factura histórica la expone")
    void s14NewTransferIsNotLegacyAndHistoricalOneIsFlagged() throws Exception {
        long table1 = createTable(1);
        long table2 = createTable(2);
        open(100000);
        createOrder(table1, wine, 1);
        createOrder(table2, wine, 1);

        as("camila", post(pay(table1)), Map.of("paymentMethod", "TRANSFER", "transferReference", "TRF-NEW"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentMethod").value("TRANSFER"))
                .andExpect(jsonPath("$.legacyTransfer").value(false));
        as("camila", post(pay(table2)), Map.of("paymentMethod", "TRANSFER", "transferReference", "TRF-OLD"))
                .andExpect(status().isCreated());
        // Simula un cobro anterior a la migración V15 (la marca solo la pone la migración).
        jdbcTemplate.update("UPDATE bill SET legacy_transfer = true WHERE transfer_reference = 'TRF-OLD'");

        as("camila", get(BILLING + "/bills/LC-2026-00002"), null)
                .andExpect(jsonPath("$.paymentMethod").value("TRANSFER"))
                .andExpect(jsonPath("$.legacyTransfer").value(true));
        as("camila", get(BILLING + "/bills"), null)
                .andExpect(jsonPath("$[0].legacyTransfer").value(true))
                .andExpect(jsonPath("$[1].legacyTransfer").value(false));
    }

    @Test
    @DisplayName("S1 un medio de pago desconocido es 400 y no se cobra")
    void s1UnknownPaymentMethodIsBadRequest() throws Exception {
        long table = createTable(1);
        open(100000);
        createOrder(table, wine, 1);

        as("camila", post(pay(table)), Map.of("paymentMethod", "BITCOIN", "transferReference", "X"))
                .andExpect(status().isBadRequest());
        assertThat(count("SELECT count(*) FROM bill")).isZero();
    }

    @Test
    @DisplayName("S1 el efectivo esperado no cambia con cobros NEQUI, DAVIPLATA ni TRANSFER y no se crean movimientos de efectivo")
    void s1DigitalPaymentsDoNotTouchExpectedCash() throws Exception {
        long table1 = createTable(1);
        long table2 = createTable(2);
        long table3 = createTable(3);
        long table4 = createTable(4);
        open(100000);
        for (long table : List.of(table1, table2, table3, table4)) {
            createOrder(table, wine, 1);
        }

        as("camila", post(pay(table1)), Map.of("paymentMethod", "NEQUI", "transferReference", "N1"))
                .andExpect(status().isCreated());
        as("camila", post(pay(table2)), Map.of("paymentMethod", "DAVIPLATA", "transferReference", "D1"))
                .andExpect(status().isCreated());
        as("camila", post(pay(table3)), Map.of("paymentMethod", "TRANSFER", "transferReference", "T1"))
                .andExpect(status().isCreated());
        as("camila", get(CASH + "/current"), null)
                .andExpect(jsonPath("$.cashSales").value(0.0))
                .andExpect(jsonPath("$.expectedCash").value(100000.0));
        assertThat(count("SELECT count(*) FROM cash_movement")).isZero();

        as("camila", post(pay(table4)), cash(18000)).andExpect(status().isCreated());
        as("camila", get(CASH + "/current"), null)
                .andExpect(jsonPath("$.cashSales").value(18000.0))
                .andExpect(jsonPath("$.expectedCash").value(118000.0));
        assertThat(count("SELECT count(*) FROM cash_movement")).isZero();
    }

    // ---------- helpers ----------

    private static String pay(long tableId) {
        return BILLING + "/tables/" + tableId + "/pay";
    }

    private static Map<String, Object> cash(double received) {
        return Map.of("paymentMethod", "CASH", "receivedAmount", received);
    }

    private void open(long amount) throws Exception {
        as("admin", post(CASH + "/sessions"), Map.of("openingAmount", amount)).andExpect(status().isCreated());
    }

    private long createTable(int number) throws Exception {
        String body = as("admin", post(TABLES), Map.of("number", number))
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

    private long createOrder(long tableId, long productId, int quantity) throws Exception {
        return createOrder(tableId, productId, quantity, lauraId);
    }

    private long createOrder(long tableId, long productId, int quantity, long waiterId) throws Exception {
        Map<String, Object> item = new HashMap<>();
        item.put("productId", productId);
        item.put("quantity", quantity);
        Map<String, Object> body = new HashMap<>();
        body.put("tableId", tableId);
        body.put("waiterId", waiterId);
        body.put("items", List.of(item));
        String response = as("camila", post(ORDERS), body).andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString();
        return json.readTree(response).get("id").asLong();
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
