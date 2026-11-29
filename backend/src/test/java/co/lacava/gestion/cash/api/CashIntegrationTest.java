package co.lacava.gestion.cash.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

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

/** LCV-HU-16: turno de caja, movimientos, conteo por denominación y cierre (D44). */
class CashIntegrationTest extends IntegrationTest {

    private static final String CASH = "/api/v1/cash";
    private static final String CURRENT = CASH + "/current";
    private static final String SESSIONS = CASH + "/sessions";
    private static final String MOVEMENTS = CURRENT + "/movements";
    private static final String COUNT = CURRENT + "/count";
    private static final String CLOSE = CURRENT + "/close";

    @Autowired
    private UserService users;

    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, String> tokens = new HashMap<>();

    @BeforeEach
    void setUp() throws Exception {
        users.create("admin", "Administrador", "admin123", Role.ADMIN);
        users.create("camila", "Camila Torres", "camila123", Role.CASHIER);
        users.create("laura", "Laura Gómez", "laura123", Role.WAITER);
        users.create("jorge", "Jorge Ruiz", "jorge123", Role.KITCHEN);
        for (String username : List.of("admin", "camila", "laura", "jorge")) {
            tokens.put(username, tokenOf(username));
        }
    }

    @Test
    @DisplayName("CA1 abre el turno con base > 0; la base cero, negativa o ausente es 400 (D54)")
    void ca1OpensTheShift() throws Exception {
        as("admin", post(SESSIONS), Map.of("openingAmount", -1))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("openingAmount"));
        as("admin", post(SESSIONS), Map.of("openingAmount", 0))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("openingAmount"))
                .andExpect(jsonPath("$.errors[0].message").value("La base inicial debe ser mayor que cero."));
        as("admin", post(SESSIONS), Map.of("openingAmount", new java.math.BigDecimal("0.004")))
                .andExpect(status().isBadRequest());
        as("admin", post(SESSIONS), new HashMap<String, Object>())
                .andExpect(status().isBadRequest());
        assertThat(count("cash_session")).isZero();

        as("admin", post(SESSIONS), Map.of("openingAmount", 100000))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.openingAmount").value(100000.0))
                .andExpect(jsonPath("$.openedByName").value("Administrador"))
                .andExpect(jsonPath("$.expectedCash").value(100000.0))
                .andExpect(jsonPath("$.countedCash").value(nullValue()))
                .andExpect(jsonPath("$.movements", hasSize(0)));
        assertThat(count("cash_session")).isEqualTo(1);

    }

    @Test
    @DisplayName("CA2 ningún campo acepta negativos: movimiento <= 0 y cantidad del conteo negativa son 400 con campo")
    void ca2NoNegativeValues() throws Exception {
        open(50000);
        as("admin", post(MOVEMENTS), Map.of("type", "IN", "amount", -5, "reason", "x"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("amount"));
        as("admin", post(MOVEMENTS), Map.of("type", "IN", "amount", 0, "reason", "x"))
                .andExpect(status().isBadRequest());
        as("admin", put(COUNT), Map.of("counts", List.of(Map.of("denomination", 1000, "quantity", -1))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value("La cantidad contada no puede ser negativa."));
        assertThat(count("cash_movement")).isZero();
    }

    @Test
    @DisplayName("CA1 un segundo turno abierto responde 409")
    void ca1OnlyOneOpenShift() throws Exception {
        open(50000);

        as("admin", post(SESSIONS), Map.of("openingAmount", 10000))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(CashService.ALREADY_OPEN));
        assertThat(count("cash_session")).isEqualTo(1);
    }

    @Test
    @DisplayName("CA1 GET /cash/current responde 204 sin turno y 200 con el resumen")
    void ca1CurrentReturns204Or200() throws Exception {
        as("camila", get(CURRENT), null).andExpect(status().isNoContent());

        open(80000);
        move("IN", 5000, "Sencillo");

        as("camila", get(CURRENT), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.openingAmount").value(80000.0))
                .andExpect(jsonPath("$.cashIn").value(5000.0))
                .andExpect(jsonPath("$.cashOut").value(0.0))
                .andExpect(jsonPath("$.expectedCash").value(85000.0))
                .andExpect(jsonPath("$.movements", hasSize(1)));
    }

    @Test
    @DisplayName("CA1 registra movimientos IN y OUT con concepto, usuario y hora")
    void ca1RegistersMovements() throws Exception {
        open(100000);

        as("admin", post(MOVEMENTS), Map.of("type", "IN", "amount", 20000, "reason", "  Aporte del dueño "))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("IN"))
                .andExpect(jsonPath("$.amount").value(20000.0))
                .andExpect(jsonPath("$.reason").value("Aporte del dueño"))
                .andExpect(jsonPath("$.userName").value("Administrador"));
        as("admin", post(MOVEMENTS), Map.of("type", "OUT", "amount", 7000, "reason", "Hielo"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("OUT"));

        assertThat(count("cash_movement")).isEqualTo(2);
    }

    @Test
    @DisplayName("CA1 un movimiento sin concepto o con monto <= 0 es 400 y no se guarda")
    void ca1MovementValidation() throws Exception {
        open(100000);

        as("admin", post(MOVEMENTS), Map.of("type", "IN", "amount", 1000, "reason", "  "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("reason"));
        as("admin", post(MOVEMENTS), Map.of("type", "OUT", "amount", 0, "reason", "Hielo"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("amount"));
        as("admin", post(MOVEMENTS), Map.of("type", "OUT", "amount", -5, "reason", "Hielo"))
                .andExpect(status().isBadRequest());
        as("admin", post(MOVEMENTS), Map.of("type", "OUT", "amount", 200000, "reason", "Demasiado"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(CashService.OUT_ABOVE_EXPECTED));

        assertThat(count("cash_movement")).isZero();
    }

    @Test
    @DisplayName("CA1 operar sin turno abierto (movimiento, conteo o cierre) responde 409")
    void ca1OperatingWithoutShiftIs409() throws Exception {
        as("admin", post(MOVEMENTS), Map.of("type", "IN", "amount", 1000, "reason", "Sencillo"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(CashService.NO_OPEN));
        as("admin", put(COUNT), Map.of("counts", List.of(Map.of("denomination", 1000, "quantity", 1))))
                .andExpect(status().isConflict());
        as("admin", post(CLOSE), null).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("CA1 el conteo por denominación calcula contado, diferencia y resultado, y se reemplaza al guardar")
    void ca1CountByDenomination() throws Exception {
        open(100000);

        as("admin", put(COUNT), Map.of("counts", List.of(
                Map.of("denomination", 50000, "quantity", 1),
                Map.of("denomination", 20000, "quantity", 2),
                Map.of("denomination", 1000, "quantity", 3))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.countedCash").value(93000.0))
                .andExpect(jsonPath("$.expectedCash").value(100000.0))
                .andExpect(jsonPath("$.difference").value(-7000.0))
                .andExpect(jsonPath("$.result").value("SHORT"))
                .andExpect(jsonPath("$.counts", hasSize(CashService.DENOMINATIONS.size())));

        saveCount(Map.of(100000, 1));
        as("camila", get(CURRENT), null)
                .andExpect(jsonPath("$.countedCash").value(100000.0))
                .andExpect(jsonPath("$.result").value("EXACT"));
        assertThat(count("cash_count")).isEqualTo(CashService.DENOMINATIONS.size());

        as("admin", put(COUNT), Map.of("counts", List.of(Map.of("denomination", 777, "quantity", 1))))
                .andExpect(status().isBadRequest());
        as("admin", put(COUNT), Map.of("counts", List.of(Map.of("denomination", 1000, "quantity", -1))))
                .andExpect(status().isBadRequest());
        as("admin", put(COUNT), Map.of("counts", List.of(
                Map.of("denomination", 1000, "quantity", 1), Map.of("denomination", 1000, "quantity", 2))))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("CA1 cerrar sin conteo registrado responde 409 y el turno sigue abierto")
    void ca1CloseWithoutCountIs409() throws Exception {
        open(100000);

        as("admin", post(CLOSE), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(CashService.COUNT_REQUIRED));
        as("camila", get(CURRENT), null).andExpect(status().isOk());
    }

    @Test
    @DisplayName("CA1 cerrar guarda esperado, contado, diferencia y cierre; resultado cuadra, sobrante o faltante")
    void ca1CloseStoresExpectedCountedAndResult() throws Exception {
        open(100000);
        move("IN", 30000, "Aporte");
        move("OUT", 10000, "Hielo");
        saveCount(Map.of(100000, 1, 20000, 1)); // 120000 vs esperado 120000

        as("admin", post(CLOSE), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.expectedCash").value(120000.0))
                .andExpect(jsonPath("$.countedCash").value(120000.0))
                .andExpect(jsonPath("$.difference").value(0.0))
                .andExpect(jsonPath("$.result").value("EXACT"))
                .andExpect(jsonPath("$.closedByName").value("Administrador"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status || ':' || expected_cash || ':' || counted_cash || ':' || difference "
                        + "FROM cash_session", String.class)).isEqualTo("CLOSED:120000.00:120000.00:0.00");
        as("camila", get(CURRENT), null).andExpect(status().isNoContent());

        open(10000);
        saveCount(Map.of(5000, 1));
        as("admin", post(CLOSE), null)
                .andExpect(jsonPath("$.difference").value(-5000.0))
                .andExpect(jsonPath("$.result").value("SHORT"));

        open(10000);
        saveCount(Map.of(20000, 1));
        as("admin", post(CLOSE), null)
                .andExpect(jsonPath("$.difference").value(10000.0))
                .andExpect(jsonPath("$.result").value("OVER"));
    }

    @Test
    @DisplayName("CA1 solo Administrador y Cajero usan la caja: Mesero y Preparación reciben 403")
    void ca1WaiterAndKitchenAreForbidden() throws Exception {
        for (String username : List.of("laura", "jorge")) {
            as(username, get(CURRENT), null).andExpect(status().isForbidden());
            as(username, post(SESSIONS), Map.of("openingAmount", 1000)).andExpect(status().isForbidden());
            as(username, post(MOVEMENTS), Map.of("type", "IN", "amount", 1000, "reason", "x"))
                    .andExpect(status().isForbidden());
            as(username, put(COUNT), Map.of("counts", List.of())).andExpect(status().isForbidden());
            as(username, post(CLOSE), null).andExpect(status().isForbidden());
        }
        assertThat(count("cash_session")).isZero();
    }

    @Test
    @DisplayName("CA1 HU-30 el Cajero recibe 403 al abrir, registrar movimientos, contar y cerrar; el Administrador sí puede")
    void hu30CashierIsForbiddenOnShiftOperations() throws Exception {
        as("camila", post(SESSIONS), Map.of("openingAmount", 1000)).andExpect(status().isForbidden());
        assertThat(count("cash_session")).isZero();

        open(100000);
        as("camila", post(MOVEMENTS), Map.of("type", "IN", "amount", 1000, "reason", "x"))
                .andExpect(status().isForbidden());
        as("camila", put(COUNT), Map.of("counts", List.of())).andExpect(status().isForbidden());
        as("camila", post(CLOSE), null).andExpect(status().isForbidden());
        assertThat(count("cash_movement")).isZero();
        assertThat(count("cash_count")).isZero();
        as("admin", get(CURRENT), null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OPEN"));

        as("admin", post(MOVEMENTS), Map.of("type", "IN", "amount", 1000, "reason", "x")).andExpect(status().isCreated());
        saveCount(Map.of(100000, 1, 1000, 1));
        as("admin", post(CLOSE), null).andExpect(status().isOk());
    }

    @Test
    @DisplayName("CA2 HU-30 el Cajero sigue leyendo GET /cash/current con el turno abierto por el Administrador")
    void hu30CashierStillReadsCurrent() throws Exception {
        as("camila", get(CURRENT), null).andExpect(status().isNoContent());
        open(80000);
        as("camila", get(CURRENT), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.openedByName").value("Administrador"));
    }

    @Test
    @DisplayName("CA2 el efectivo esperado es base + entradas - salidas (+ facturas en efectivo del turno, 0 por ahora)")
    void ca2ExpectedCashIsBasePlusInMinusOut() throws Exception {
        open(100000);
        move("IN", 50000, "Aporte");
        move("OUT", 20000, "Proveedor");
        move("IN", 5000, "Sencillo");

        as("camila", get(CURRENT), null)
                .andExpect(jsonPath("$.cashSales").value(0.0))
                .andExpect(jsonPath("$.cashIn").value(55000.0))
                .andExpect(jsonPath("$.cashOut").value(20000.0))
                .andExpect(jsonPath("$.expectedCash").value(135000.0));
    }

    @Test
    @DisplayName("CA1 montos con más de 2 decimales o más de 12 enteros son 400 en el campo")
    void ca1AmountsMustFitNumeric() throws Exception {
        as("admin", post(SESSIONS), Map.of("openingAmount", new java.math.BigDecimal("10.005")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("openingAmount"));
        as("admin", post(SESSIONS), Map.of("openingAmount", new java.math.BigDecimal("1000000000000")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("openingAmount"));
        open(100000);
        as("admin", post(MOVEMENTS), Map.of("type", "IN", "amount", new java.math.BigDecimal("10.005"), "reason", "x"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("amount"));
        as("admin", post(MOVEMENTS),
                Map.of("type", "IN", "amount", new java.math.BigDecimal("1000000000000"), "reason", "x"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("amount"));
    }

    @Test
    @DisplayName("CA1 un turno con montos con decimales cierra sin error (CHECK de cierre)")
    void ca1ShiftWithDecimalsCloses() throws Exception {
        as("admin", post(SESSIONS), Map.of("openingAmount", new java.math.BigDecimal("100000.50")))
                .andExpect(status().isCreated());
        as("admin", post(MOVEMENTS), Map.of("type", "IN", "amount", new java.math.BigDecimal("10.25"), "reason", "x"))
                .andExpect(status().isCreated());
        saveCount(Map.of(100000, 1));
        as("admin", post(CLOSE), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.expectedCash").value(100010.75))
                .andExpect(jsonPath("$.result").value("SHORT"));
    }

    @Test
    @DisplayName("CA1 dos aperturas simultáneas: una crea el turno y la otra responde 409, nunca 500")
    void ca1ConcurrentOpensGiveConflict() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Callable<Integer> task = () -> {
                start.await();
                return as("admin", post(SESSIONS), Map.of("openingAmount", 1000))
                        .andReturn().getResponse().getStatus();
            };
            Future<Integer> a = pool.submit(task);
            Future<Integer> b = pool.submit(task);
            start.countDown();
            assertThat(List.of(a.get(), b.get())).containsExactlyInAnyOrder(201, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("cash_session")).isEqualTo(1);
    }

    private void open(long amount) throws Exception {
        as("admin", post(SESSIONS), Map.of("openingAmount", amount)).andExpect(status().isCreated());
    }

    private void move(String type, long amount, String reason) throws Exception {
        as("admin", post(MOVEMENTS), Map.of("type", type, "amount", amount, "reason", reason))
                .andExpect(status().isCreated());
    }

    private void saveCount(Map<Integer, Integer> quantities) throws Exception {
        List<Map<String, Object>> lines = quantities.entrySet().stream()
                .map(e -> Map.<String, Object>of("denomination", e.getKey(), "quantity", e.getValue()))
                .toList();
        as("admin", put(COUNT), Map.of("counts", lines)).andExpect(status().isOk());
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
