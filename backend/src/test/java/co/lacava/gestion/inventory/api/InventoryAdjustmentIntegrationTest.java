package co.lacava.gestion.inventory.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;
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

import co.lacava.gestion.inventory.application.InventoryService;
import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.ObjectMapper;

class InventoryAdjustmentIntegrationTest extends IntegrationTest {

    private static final String ADJUSTMENTS = "/api/v1/inventory/adjustments";
    private static final String MOVEMENTS = "/api/v1/inventory/movements";
    private static final Instant NOW = Instant.parse("2026-03-10T04:00:00Z");
    private static final LocalDate TODAY = LocalDate.parse("2026-03-09");

    @Autowired
    private UserService users;

    @Autowired
    private InventoryService inventory;

    private final ObjectMapper json = new ObjectMapper();
    private final Map<Role, String> tokens = new HashMap<>();
    private long adminId;

    @BeforeEach
    void createUsersAndFixClock() throws Exception {
        adminId = users.create("admin", "Administrador", "admin123", Role.ADMIN).getId();
        users.create("camila", "Camila Torres", "camila123", Role.CASHIER);
        users.create("laura", "Laura Gómez", "laura123", Role.WAITER);
        users.create("jorge", "Jorge Ruiz", "jorge123", Role.KITCHEN);
        tokens.put(Role.ADMIN, tokenOf("admin"));
        tokens.put(Role.CASHIER, tokenOf("camila"));
        tokens.put(Role.WAITER, tokenOf("laura"));
        tokens.put(Role.KITCHEN, tokenOf("jorge"));
        clock.fixAt(NOW);
    }

    @Test
    @DisplayName("T4 el conteo físico positivo crea un lote con vencimiento real y un movimiento firmado con snapshots")
    void positiveCountCreatesNewLot() throws Exception {
        long productId = createProduct();
        receive(productId, 4, TODAY.plusDays(10));

        as(Role.ADMIN, post(ADJUSTMENTS), adjustment(productId, 7, "Conteo físico", TODAY.plusDays(20)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delta").value(3))
                .andExpect(jsonPath("$.previousStock").value(4))
                .andExpect(jsonPath("$.newStock").value(7));
        assertThat(jdbcTemplate.queryForList("SELECT quantity_received FROM stock_lot ORDER BY id", Integer.class))
                .containsExactly(4, 3);
        assertThat(jdbcTemplate.queryForMap("SELECT quantity, previous_stock, new_stock, origin FROM stock_movement "
                + "WHERE type = 'ADJUSTMENT_IN'")).containsEntry("quantity", 3)
                .containsEntry("previous_stock", 4).containsEntry("new_stock", 7)
                .containsEntry("origin", "INVENTORY");
    }

    @Test
    @DisplayName("T4 el conteo físico negativo descuenta FEFO con movimientos firmados y snapshots consecutivos")
    void negativeCountConsumesFefo() throws Exception {
        long productId = createProduct();
        long first = receive(productId, 3, TODAY.plusDays(2));
        long second = receive(productId, 5, TODAY.plusDays(8));

        as(Role.ADMIN, post(ADJUSTMENTS), adjustment(productId, 4, "Conteo físico", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delta").value(-4))
                .andExpect(jsonPath("$.previousStock").value(8))
                .andExpect(jsonPath("$.newStock").value(4));
        assertThat(jdbcTemplate.queryForObject("SELECT quantity_available FROM stock_lot WHERE id = ?", Integer.class,
                first)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT quantity_available FROM stock_lot WHERE id = ?", Integer.class,
                second)).isEqualTo(4);
        assertThat(jdbcTemplate.queryForList("SELECT quantity FROM stock_movement WHERE type = 'ADJUSTMENT_OUT' "
                + "ORDER BY id", Integer.class)).containsExactly(-3, -1);
        assertThat(jdbcTemplate.queryForList("SELECT previous_stock FROM stock_movement WHERE type = 'ADJUSTMENT_OUT' "
                + "ORDER BY id", Integer.class)).containsExactly(8, 5);
        assertThat(jdbcTemplate.queryForList("SELECT new_stock FROM stock_movement WHERE type = 'ADJUSTMENT_OUT' "
                + "ORDER BY id", Integer.class)).containsExactly(5, 4);
    }

    @Test
    @DisplayName("T4 ajuste inválido o que excede existencia no altera lotes ni historial")
    void invalidCountLeavesDataUnchanged() throws Exception {
        long productId = createProduct();
        long lotId = receive(productId, 5, TODAY.plusDays(3));
        long movementCount = count("SELECT count(*) FROM stock_movement");

        as(Role.ADMIN, post(ADJUSTMENTS), adjustment(productId, 6, "Ajuste", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("expiresOn"));
        as(Role.ADMIN, post(ADJUSTMENTS), adjustment(productId, 6, "Ajuste", TODAY.minusDays(1)))
                .andExpect(status().isBadRequest());
        as(Role.ADMIN, post(ADJUSTMENTS), adjustment(productId, -1, "Ajuste", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("countedStock"));
        as(Role.ADMIN, post(ADJUSTMENTS), adjustment(productId, 8, "Ajuste", null))
                .andExpect(status().isBadRequest());

        assertThat(jdbcTemplate.queryForObject("SELECT quantity_available FROM stock_lot WHERE id = ?", Integer.class,
                lotId)).isEqualTo(5);
        assertThat(count("SELECT count(*) FROM stock_movement")).isEqualTo(movementCount);
    }

    @Test
    @DisplayName("T4 un error de persistencia revierte lote y movimiento del ajuste en la misma transacción")
    void adjustmentPersistenceFailureRollsBack() throws Exception {
        long productId = createProduct();

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> inventory.adjustCount(productId, 4, "Conteo",
                TODAY.plusDays(5), Long.MAX_VALUE));

        assertThat(count("SELECT count(*) FROM stock_lot")).isZero();
        assertThat(count("SELECT count(*) FROM stock_movement")).isZero();
    }

    @Test
    @DisplayName("T4 ajustes simultáneos al mismo conteo se serializan y no duplican el sobrante")
    void concurrentCountsDoNotDuplicatePositiveDelta() throws Exception {
        long productId = createProduct();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return as(Role.ADMIN, post(ADJUSTMENTS), adjustment(productId, 5, "Conteo", TODAY.plusDays(5)))
                            .andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            assertThat(results.get(0).get(30, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(results.get(1).get(30, TimeUnit.SECONDS)).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }

        assertThat(jdbcTemplate.queryForObject("SELECT sum(quantity_available) FROM stock_lot", Integer.class))
                .isEqualTo(5);
        assertThat(count("SELECT count(*) FROM stock_movement WHERE type = 'ADJUSTMENT_IN'")).isEqualTo(1);
    }

    @Test
    @DisplayName("T4 ajuste exige autenticación y permiso de administrador; historial no ofrece edición ni borrado")
    void adjustmentPermissionsAndHistoryReadOnly() throws Exception {
        long productId = createProduct();
        for (Role role : List.of(Role.CASHIER, Role.WAITER, Role.KITCHEN)) {
            as(role, post(ADJUSTMENTS), adjustment(productId, 1, "Conteo", TODAY.plusDays(1)))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(post(ADJUSTMENTS).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(adjustment(productId, 1, "Conteo", TODAY.plusDays(1)))))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(MOVEMENTS)).andExpect(status().isUnauthorized());

        mockMvc.perform(get(MOVEMENTS + "/1").header("Authorization", "Bearer " + tokens.get(Role.ADMIN)))
                .andExpect(status().isNotFound());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(MOVEMENTS + "/1")
                .header("Authorization", "Bearer " + tokens.get(Role.ADMIN)))
                .andExpect(status().isNotFound());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(MOVEMENTS + "/1")
                .header("Authorization", "Bearer " + tokens.get(Role.ADMIN)))
                .andExpect(status().isNotFound());
        assertThat(count("SELECT count(*) FROM stock_movement")).isZero();
    }

    private long createProduct() throws Exception {
        String response = as(Role.ADMIN, post("/api/v1/products"), Map.of("name", "Producto", "categoryId",
                categoryId("Vinos"), "price", 20000)).andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString();
        return json.readTree(response).get("id").asLong();
    }

    private long receive(long productId, int quantity, LocalDate expiresOn) {
        return inventory.receiveLot(productId, quantity, expiresOn, null, adminId).id();
    }

    private static Map<String, Object> adjustment(long productId, int countedStock, String reason, LocalDate expiresOn) {
        Map<String, Object> body = new HashMap<>();
        body.put("productId", productId);
        body.put("countedStock", countedStock);
        body.put("reason", reason);
        body.put("expiresOn", expiresOn == null ? null : expiresOn.toString());
        return body;
    }

    private long count(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    private ResultActions as(Role role, MockHttpServletRequestBuilder request, Object body) throws Exception {
        request.header("Authorization", "Bearer " + tokens.get(role));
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
