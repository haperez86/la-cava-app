package co.lacava.gestion.notifications.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import co.lacava.gestion.inventory.application.InventoryService;
import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.ObjectMapper;

/** LCV-HU-38 CA2 y CA4: aviso "Cuenta lista para cobrar" a Cajero y Administrador; pedidos del staff en una cuenta. */
class AccountReadyIntegrationTest extends IntegrationTest {

    private static final String NOTIFICATIONS = "/api/v1/notifications";
    private static final String ORDERS = "/api/v1/orders";

    @Autowired
    private UserService users;

    @Autowired
    private InventoryService inventory;

    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, String> tokens = new HashMap<>();
    private long lauraId;
    private long wineId;
    private long camilaId;
    private long adminId;

    @BeforeEach
    void setUp() throws Exception {
        adminId = users.create("admin", "Administrador", "admin123", Role.ADMIN).getId();
        camilaId = users.create("camila", "Camila Torres", "camila123", Role.CASHIER).getId();
        lauraId = users.create("laura", "Laura Gómez", "laura123", Role.WAITER).getId();
        long inactiveId = users.create("inactiva", "Cajera Inactiva", "inactiva123", Role.CASHIER).getId();
        jdbcTemplate.update("UPDATE app_user SET active = FALSE WHERE id = ?", inactiveId);
        for (String username : List.of("admin", "camila", "laura")) {
            tokens.put(username, tokenOf(username));
        }
        Map<String, Object> product = new HashMap<>();
        product.put("name", "Copa de vino tinto");
        product.put("categoryId", categoryId("Carta"));
        product.put("price", 18000);
        wineId = idOf(as("admin", post("/api/v1/products"), product));
        inventory.receiveLot(wineId, 100, LocalDate.now().plusYears(3), null, adminId);
    }

    @Test
    @DisplayName("CA2 al entregar el último pedido abierto de una cuenta de cliente se avisa a Cajero y Administrador "
            + "con el texto exacto, no a meseros ni a usuarios inactivos")
    void ca2AccountReadyNotifiesCashierAndAdmin() throws Exception {
        long tab = openTab("Ana Pérez");
        long ticket = jdbcTemplate.queryForObject("SELECT ticket_number FROM dining_table WHERE id = ?", Long.class, tab);
        long first = createOrder("laura", tab);
        long second = createOrder("laura", tab);
        as("laura", post(ORDERS + "/" + first + "/ready"), null).andExpect(status().isOk());
        as("laura", post(ORDERS + "/" + first + "/deliver"), null).andExpect(status().isOk());
        // Queda el segundo pedido abierto: no se avisa todavía.
        assertThat(count("SELECT count(*) FROM notification WHERE message LIKE 'Cuenta lista para cobrar%'")).isZero();

        as("laura", post(ORDERS + "/" + second + "/ready"), null).andExpect(status().isOk());
        as("laura", post(ORDERS + "/" + second + "/deliver"), null).andExpect(status().isOk());

        String expected = "Cuenta lista para cobrar · Ana Pérez (ticket " + ticket + ")";
        List<Long> recipients = jdbcTemplate.queryForList(
                "SELECT user_id FROM notification WHERE message = ? AND read_at IS NULL", Long.class, expected);
        assertThat(recipients).containsExactlyInAnyOrder(camilaId, adminId);
        as("camila", get(NOTIFICATIONS + "/unread"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].message").value(expected));
        as("admin", get(NOTIFICATIONS + "/unread"), null).andExpect(jsonPath("$.length()").value(1));
        as("laura", get(NOTIFICATIONS + "/unread"), null).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("CA2 un pedido que aún está pendiente o listo en la cuenta impide el aviso; en una mesa fija dice 'Mesa N'")
    void ca2NoNoticeWhileAnotherOrderOpenAndFixedTableText() throws Exception {
        long table = idOf(as("admin", post("/api/v1/tables"), Map.of("number", 4)));
        long tab = openTab("Luis");
        long ofTab = createOrder("laura", tab);
        long pendingOfTab = createOrder("laura", tab);
        as("laura", post(ORDERS + "/" + ofTab + "/ready"), null).andExpect(status().isOk());
        as("laura", post(ORDERS + "/" + ofTab + "/deliver"), null).andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM notification")).isZero();
        assertThat(pendingOfTab).isPositive();

        long fixed = createOrderAs("admin", table);
        as("admin", post(ORDERS + "/" + fixed + "/ready"), null).andExpect(status().isOk());
        as("admin", post(ORDERS + "/" + fixed + "/deliver"), null).andExpect(status().isOk());
        as("camila", get(NOTIFICATIONS + "/unread"), null).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].message").value("Cuenta lista para cobrar · Mesa 4"));
    }

    @Test
    @DisplayName("CA2 el evento notification por SSE llega a Cajero y Administrador tras el commit, no al mesero")
    void ca2SseReachesCashierAndAdmin() throws Exception {
        MvcResult camila = openStream("camila");
        MvcResult admin = openStream("admin");
        MvcResult laura = openStream("laura");
        long tab = openTab("Marta");
        long order = createOrder("laura", tab);
        as("laura", post(ORDERS + "/" + order + "/ready"), null).andExpect(status().isOk());
        as("laura", post(ORDERS + "/" + order + "/deliver"), null).andExpect(status().isOk());

        await().atMost(Duration.ofSeconds(5)).until(() -> body(camila).contains("Cuenta lista para cobrar · Marta")
                && body(admin).contains("Cuenta lista para cobrar · Marta"));
        assertThat(body(laura)).doesNotContain("Cuenta lista para cobrar");
    }

    @Test
    @DisplayName("CA2 el aviso se marca leído al cobrar la cuenta")
    void ca2NoticeReadWhenAccountPaid() throws Exception {
        as("admin", post("/api/v1/cash/sessions"), Map.of("openingAmount", 100000)).andExpect(status().isCreated());
        long tab = openTab("Sofía");
        long order = createOrder("laura", tab);
        as("laura", post(ORDERS + "/" + order + "/ready"), null).andExpect(status().isOk());
        as("laura", post(ORDERS + "/" + order + "/deliver"), null).andExpect(status().isOk());
        as("camila", get(NOTIFICATIONS + "/unread"), null).andExpect(jsonPath("$.length()").value(1));

        as("camila", post("/api/v1/billing/tables/" + tab + "/pay"),
                Map.of("paymentMethod", "CASH", "receivedAmount", 20000)).andExpect(status().isCreated());

        as("camila", get(NOTIFICATIONS + "/unread"), null).andExpect(jsonPath("$.length()").value(0));
        as("admin", get(NOTIFICATIONS + "/unread"), null).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("CA4 el Cajero y el Administrador crean pedidos en una cuenta de cliente asignando el mesero")
    void ca4StaffCreatesOrdersInTabWithWaiter() throws Exception {
        long tab = openTab("Carlos");
        long byCashier = createOrderAs("camila", tab);
        long byAdmin = createOrderAs("admin", tab);

        assertThat(jdbcTemplate.queryForObject("SELECT waiter_id FROM customer_order WHERE id = ?", Long.class,
                byCashier)).isEqualTo(lauraId);
        assertThat(jdbcTemplate.queryForObject("SELECT created_by FROM customer_order WHERE id = ?", Long.class,
                byAdmin)).isEqualTo(adminId);
        // Sin mesero → 400 en waiterId.
        Map<String, Object> body = orderBody(tab);
        body.remove("waiterId");
        as("camila", post(ORDERS), body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("waiterId"));
    }

    @Test
    @DisplayName("CA4 el aviso 'Nuevo pedido' de una cuenta de cliente dice 'Nombre (ticket N)', no 'Mesa 0'")
    void ca4NewOrderNoticeNamesTheTab() throws Exception {
        users.create("jorge", "Jorge Ruiz", "jorge123", Role.KITCHEN);
        long tab = openTab("Valentina");
        long ticket = jdbcTemplate.queryForObject("SELECT ticket_number FROM dining_table WHERE id = ?", Long.class, tab);
        long order = createOrderAs("camila", tab);

        assertThat(jdbcTemplate.queryForObject("SELECT message FROM notification WHERE type = 'ORDER_CREATED'",
                String.class)).isEqualTo("Nuevo pedido #" + order + " · Valentina (ticket " + ticket + ")");
    }

    @Test
    @DisplayName("CA4 abrir una cuenta emite order-changed (con tableId) a todos los conectados tras el commit; "
            + "un 422 no emite nada")
    void ca4OpeningATabBroadcastsOrderChanged() throws Exception {
        MvcResult laura = openStream("laura");
        MvcResult admin = openStream("admin");
        as("camila", post("/api/v1/tables/tabs"), Map.of("customerName", " ")).andExpect(status().isUnprocessableContent());
        long tab = openTab("Nueva");

        await().atMost(Duration.ofSeconds(5)).until(() -> body(laura).contains("event:order-changed")
                && body(admin).contains("event:order-changed"));
        assertThat(body(laura)).contains("\"tableId\":" + tab);
        assertThat(body(laura).split("event:order-changed", -1)).hasSize(2);
    }

    @Test
    @DisplayName("CA4 el Cajero ve en la cuenta (GET /tables/{id}/account) los pedidos de cualquier mesero con su estado")
    void ca4StaffSeesOrdersOfAnyWaiterInAccount() throws Exception {
        long tab = openTab("Pedro");
        long order = createOrder("laura", tab);
        as("laura", post(ORDERS + "/" + order + "/ready"), null).andExpect(status().isOk());

        as("camila", get("/api/v1/tables/" + tab + "/account"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.account.orders.length()").value(1))
                .andExpect(jsonPath("$.account.orders[0].status").value("READY"));
    }

    @Test
    @DisplayName("HU-40 CA2 el mesero lee la cuenta de cliente con los pedidos entregados; una mesa fija sigue en 403")
    void hu40Ca2WaiterReadsTabAccountWithDeliveredOrders() throws Exception {
        long tab = openTab("Elena");
        long order = createOrder("laura", tab);
        as("laura", post(ORDERS + "/" + order + "/ready"), null).andExpect(status().isOk());
        as("laura", post(ORDERS + "/" + order + "/deliver"), null).andExpect(status().isOk());
        long table = idOf(as("admin", post("/api/v1/tables"), Map.of("number", 7)));

        as("laura", get("/api/v1/tables/" + tab + "/account"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.account.orders.length()").value(1))
                .andExpect(jsonPath("$.account.orders[0].status").value("DELIVERED"));
        as("laura", get("/api/v1/tables/" + table + "/account"), null).andExpect(status().isForbidden());
    }

    private static String body(MvcResult stream) throws Exception {
        return stream.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private MvcResult openStream(String username) throws Exception {
        String response = as(username, post(NOTIFICATIONS + "/stream-ticket"), null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String ticket = json.readTree(response).get("ticket").asString();
        return mockMvc.perform(get(NOTIFICATIONS + "/stream").param("ticket", ticket)
                .accept(MediaType.TEXT_EVENT_STREAM)).andExpect(request().asyncStarted()).andReturn();
    }

    private long openTab(String name) throws Exception {
        return idOf(as("camila", post("/api/v1/tables/tabs"), Map.of("customerName", name)));
    }

    private Map<String, Object> orderBody(long tableId) {
        Map<String, Object> item = new HashMap<>();
        item.put("productId", wineId);
        item.put("quantity", 1);
        Map<String, Object> body = new HashMap<>();
        body.put("tableId", tableId);
        body.put("waiterId", lauraId);
        body.put("items", List.of(item));
        return body;
    }

    /** Pedido de la mesa/cuenta creado por el mesero Laura (cuenta de cliente) . */
    private long createOrder(String waiter, long tableId) throws Exception {
        return idOf(as(waiter, post(ORDERS), orderBody(tableId)));
    }

    private long createOrderAs(String staff, long tableId) throws Exception {
        return idOf(as(staff, post(ORDERS), orderBody(tableId)));
    }

    private int count(String sql) {
        return jdbcTemplate.queryForObject(sql, Integer.class);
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
