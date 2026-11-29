package co.lacava.gestion.orders.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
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

import co.lacava.gestion.inventory.application.InventoryService;
import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.ObjectMapper;

/** LCV-HU-36: el mesero marca Listo y Entregado; sin paso por "En preparación" ni aviso al mesero (D63). */
class WaiterReadyDeliveredIntegrationTest extends IntegrationTest {

    private static final String ORDERS = "/api/v1/orders/";
    private static final Instant NOW = Instant.parse("2026-03-10T04:00:00Z");

    @Autowired
    private UserService users;

    @Autowired
    private InventoryService inventory;

    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, String> tokens = new HashMap<>();
    private long lauraId;
    private long tableId;
    private long wineId;
    private long lotId;

    @BeforeEach
    void setUp() throws Exception {
        long adminId = users.create("admin", "Administrador", "admin123", Role.ADMIN).getId();
        lauraId = users.create("laura", "Laura Gómez", "laura123", Role.WAITER).getId();
        users.create("marta", "Marta Ríos", "marta123", Role.WAITER);
        users.create("jorge", "Jorge Ruiz", "jorge123", Role.KITCHEN);
        users.create("pablo", "Pablo Cano", "pablo123", Role.CASHIER);
        for (String username : List.of("admin", "laura", "marta", "jorge", "pablo")) {
            tokens.put(username, tokenOf(username));
        }
        clock.fixAt(NOW);
        tableId = idOf(as("admin", post("/api/v1/tables"), Map.of("number", 3)));
        Map<String, Object> product = new HashMap<>();
        product.put("name", "Copa de vino tinto");
        product.put("categoryId", categoryId("Carta"));
        product.put("price", 18000);
        wineId = idOf(as("admin", post("/api/v1/products"), product));
        inventory.receiveLot(wineId, 100, LocalDate.parse("2026-03-09").plusDays(30), null, adminId);
        lotId = jdbcTemplate.queryForObject("SELECT id FROM stock_lot WHERE product_id = ?", Long.class, wineId);
    }

    @Test
    @DisplayName("CA1 el mesero dueño pasa su pedido PENDING → READY → DELIVERED sin pasar por IN_PREPARATION")
    void ca1OwnerWaiterMarksReadyAndDelivered() throws Exception {
        long id = createOrder();
        clock.fixAt(NOW.plusSeconds(600));
        as("laura", post(ORDERS + id + "/ready"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.readyAt").value("2026-03-10T04:10:00Z"));
        as("laura", post(ORDERS + id + "/deliver"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELIVERED"));
    }

    @Test
    @DisplayName("CA1 otro mesero no puede marcar listo (404 como deliver), cajero 403, admin puede; READY → READY y "
            + "DELIVERED → READY responden 409")
    void ca1OtherWaiterRejectedAndInvalidTransitions() throws Exception {
        long id = createOrder();
        as("marta", post(ORDERS + id + "/ready"), null).andExpect(status().isNotFound());
        as("pablo", post(ORDERS + id + "/ready"), null).andExpect(status().isForbidden());
        assertThat(statusOf(id)).isEqualTo("PENDING");
        as("admin", post(ORDERS + id + "/ready"), null).andExpect(status().isOk());
        as("laura", post(ORDERS + id + "/ready"), null).andExpect(status().isConflict());
        as("laura", post(ORDERS + id + "/deliver"), null).andExpect(status().isOk());
        as("laura", post(ORDERS + id + "/ready"), null).andExpect(status().isConflict());
        as("laura", post(ORDERS + 999999 + "/ready"), null).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("CA2 el pedido nuevo nunca pasa por IN_PREPARATION: startedAt nulo")
    void ca2NewOrderSkipsInPreparation() throws Exception {
        long id = createOrder();
        as("laura", post(ORDERS + id + "/ready"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.startedAt").doesNotExist());
        assertThat(jdbcTemplate.queryForObject("SELECT started_at IS NULL FROM customer_order WHERE id = ?",
                Boolean.class, id)).isTrue();
    }

    @Test
    @DisplayName("CA2 un pedido histórico IN_PREPARATION sigue listándose y puede pasar a READY")
    void ca2HistoricInPreparationStillListedAndReadyable() throws Exception {
        long id = createOrder();
        jdbcTemplate.update("UPDATE customer_order SET status = 'IN_PREPARATION', started_at = now() WHERE id = ?", id);
        as("laura", get(ORDERS + "mine"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("IN_PREPARATION"));
        as("jorge", get("/api/v1/kitchen/board"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("IN_PREPARATION"));
        as("laura", post(ORDERS + id + "/ready"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"));
    }

    @Test
    @DisplayName("CA3 al marcar listo no se crea ningún aviso para el mesero")
    void ca3ReadyCreatesNoNotification() throws Exception {
        long id = createOrder();
        as("laura", post(ORDERS + id + "/ready"), null).andExpect(status().isOk());
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM notification WHERE type = 'ORDER_READY'",
                Integer.class)).isZero();
        as("laura", get("/api/v1/notifications/unread"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("CA4 cancelar en PENDING devuelve las cantidades a sus lotes; en READY → 409")
    void ca4CancelOnlyInPendingReturnsStock() throws Exception {
        long pending = createOrder();
        assertThat(available()).isEqualTo(99);
        as("pablo", post(ORDERS + pending + "/cancel"), Map.of("reason", "Cliente se fue")).andExpect(status().isOk());
        assertThat(available()).isEqualTo(100);

        long ready = createOrder();
        as("laura", post(ORDERS + ready + "/ready"), null).andExpect(status().isOk());
        as("pablo", post(ORDERS + ready + "/cancel"), Map.of("reason", "Cliente se fue")).andExpect(status().isConflict());
        assertThat(available()).isEqualTo(99);
        assertThat(statusOf(ready)).isEqualTo("READY");
    }

    private int available() {
        return jdbcTemplate.queryForObject("SELECT quantity_available FROM stock_lot WHERE id = ?", Integer.class,
                lotId);
    }

    private String statusOf(long id) {
        return jdbcTemplate.queryForObject("SELECT status FROM customer_order WHERE id = ?", String.class, id);
    }

    private long createOrder() throws Exception {
        Map<String, Object> item = new HashMap<>();
        item.put("productId", wineId);
        item.put("quantity", 1);
        Map<String, Object> body = new HashMap<>();
        body.put("tableId", tableId);
        body.put("waiterId", lauraId);
        body.put("items", List.of(item));
        return idOf(as("admin", post("/api/v1/orders"), body));
    }

    private long idOf(ResultActions result) throws Exception {
        String response = result.andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("id").asLong();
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
