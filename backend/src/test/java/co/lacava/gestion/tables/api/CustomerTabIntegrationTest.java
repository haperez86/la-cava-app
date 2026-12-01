package co.lacava.gestion.tables.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import co.lacava.gestion.inventory.application.InventoryService;
import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.ObjectMapper;

/** LCV-HU-35 (D61, D62): cuenta de cliente (TAB) sobre dining_table, pedidos, listado y cobro. */
class CustomerTabIntegrationTest extends IntegrationTest {

    private static final String TABS = "/api/v1/tables/tabs";
    private static final String TABLES = "/api/v1/tables";
    private static final String ORDERS = "/api/v1/orders";
    private static final String OPEN_ACCOUNTS = "/api/v1/billing/open-accounts";
    private static final String CASH = "/api/v1/cash";

    @Autowired
    private UserService users;

    @Autowired
    private InventoryService inventory;

    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, String> tokens = new HashMap<>();
    private long adminId;
    private long lauraId;
    private long wine;

    @BeforeEach
    void setUp() throws Exception {
        adminId = users.create("admin", "Administrador", "admin123", Role.ADMIN).getId();
        users.create("camila", "Camila Torres", "camila123", Role.CASHIER);
        lauraId = users.create("laura", "Laura Gómez", "laura123", Role.WAITER).getId();
        users.create("andres", "Andrés Rojas", "andres123", Role.WAITER);
        for (String username : List.of("admin", "camila", "laura", "andres")) {
            tokens.put(username, tokenOf(username));
        }
        Map<String, Object> product = new HashMap<>();
        product.put("name", "Copa de vino tinto");
        product.put("categoryId", categoryId("Carta"));
        product.put("price", 18000);
        String created = as("admin", post("/api/v1/products"), product).andExpect(status().isCreated()).andReturn()
                .getResponse().getContentAsString();
        wine = json.readTree(created).get("id").asLong();
        inventory.receiveLot(wine, 100, LocalDate.now().plusYears(3), null, adminId);
    }

    @Test
    @DisplayName("CA1 las filas existentes quedan TABLE con sus datos intactos, existe tab_ticket_seq y el CHECK por tipo se aplica")
    void ca1ExistingRowsStayTable() throws Exception {
        long table = createTable(7);

        assertThat(jdbcTemplate.queryForObject("SELECT kind FROM dining_table WHERE id = ?", String.class, table))
                .isEqualTo("TABLE");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT customer_name IS NULL AND ticket_number IS NULL AND closed_at IS NULL AND number = 7 "
                        + "AND qr_token IS NOT NULL AND pin IS NOT NULL FROM dining_table WHERE id = ?",
                Boolean.class, table)).isTrue();
        assertThat(count("SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace "
                + "WHERE c.relkind = 'S' AND c.relname = 'tab_ticket_seq' AND n.nspname = current_schema()"))
                .isEqualTo(1);
        // El CHECK por tipo impide una cuenta de cliente con número.
        assertThatThrownBy(() -> jdbcTemplate.update("INSERT INTO dining_table (kind, number, created_at, "
                + "token_rotated_at, active, customer_name, ticket_number) VALUES ('TAB', 9, now(), now(), true, 'X', 1)"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("CA2 Administrador, Cajero y Mesero abren cuenta con nombre; vacío o blank → 422 en customerName; ticket incremental")
    void ca2OpenTab() throws Exception {
        JsonTab first = openTab("admin", "  Ana Pérez ");
        JsonTab second = openTab("camila", "Luis");
        JsonTab third = openTab("laura", "Marta");

        assertThat(second.ticket).isEqualTo(first.ticket + 1);
        assertThat(third.ticket).isEqualTo(second.ticket + 1);
        assertThat(jdbcTemplate.queryForObject("SELECT customer_name FROM dining_table WHERE ticket_number = ?",
                String.class, first.ticket)).isEqualTo("Ana Pérez");
        as("admin", post(TABS), Map.of("customerName", "Otro")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerName").value("Otro"))
                .andExpect(jsonPath("$.id").isNumber());
        for (String blank : new String[] { "", "   " }) {
            as("laura", post(TABS), Map.of("customerName", blank)).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.errors[0].field").value("customerName"));
        }
        as("laura", post(TABS), Map.of()).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("customerName"));
        as("laura", post(TABS), Map.of("customerName", "x".repeat(81))).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].field").value("customerName"));
    }

    @Test
    @DisplayName("CA3 el mesero crea pedidos en una cuenta de cliente sin QR; otro mesero no opera ese pedido; cuenta cobrada → 409")
    void ca3WaiterOrdersOnTab() throws Exception {
        long tab = openTab("laura", "Ana").id;

        long order = createOrder("laura", tab, null);
        assertThat(jdbcTemplate.queryForObject("SELECT waiter_id FROM customer_order WHERE id = ?", Long.class,
                order)).isEqualTo(lauraId);

        jdbcTemplate.update("UPDATE customer_order SET status = 'READY' WHERE id = ?", order);
        as("andres", post(ORDERS + "/" + order + "/deliver"), null).andExpect(status().isNotFound());
        as("andres", get(ORDERS + "/" + order), null).andExpect(status().isNotFound());
        as("laura", post(ORDERS + "/" + order + "/deliver"), null).andExpect(status().isOk());

        jdbcTemplate.update("UPDATE dining_table SET closed_at = now() WHERE id = ?", tab);
        orderRequest("laura", tab, null).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("CA4 el listado de cuentas abiertas incluye las de cliente con nombre y ticket, y las mesas siguen igual")
    void ca4ListingIncludesTabs() throws Exception {
        long table = createTable(1);
        orderRequest("camila", table, lauraId).andExpect(status().isCreated());
        JsonTab tab = openTab("camila", "Ana");
        createOrder("laura", tab.id, null);
        openTab("camila", "Sin pedidos");

        as("camila", get(OPEN_ACCOUNTS), null).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].tableNumber").value(1))
                .andExpect(jsonPath("$[0].customerName").value(nullValue()))
                .andExpect(jsonPath("$[1].tableId").value(tab.id))
                .andExpect(jsonPath("$[1].customerName").value("Ana"))
                .andExpect(jsonPath("$[1].ticketNumber").value(tab.ticket))
                .andExpect(jsonPath("$[1].total").value(18000.0));
        as("laura", get(TABS), null).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].customerName").value("Ana"))
                .andExpect(jsonPath("$[0].openOrders").value(1))
                .andExpect(jsonPath("$[1].openOrders").value(0));
        // La lista de mesas fijas no incluye cuentas de cliente.
        as("camila", get(TABLES), null).andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    @DisplayName("CA5 cobrar una cuenta de cliente la cierra (closed_at), sale del listado y la factura y la caja funcionan igual")
    void ca5PayClosesTab() throws Exception {
        as("admin", post(CASH + "/sessions"), Map.of("openingAmount", 100000)).andExpect(status().isCreated());
        JsonTab tab = openTab("camila", "Ana");
        createOrder("laura", tab.id, null);

        as("camila", post("/api/v1/billing/tables/" + tab.id + "/pay"),
                Map.of("paymentMethod", "CASH", "receivedAmount", 20000)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.total").value(18000.0))
                .andExpect(jsonPath("$.changeAmount").value(2000.0));

        assertThat(jdbcTemplate.queryForObject("SELECT closed_at IS NOT NULL FROM dining_table WHERE id = ?",
                Boolean.class, tab.id)).isTrue();
        assertThat(count("SELECT count(*) FROM bill WHERE table_id = " + tab.id)).isEqualTo(1);
        as("camila", get(OPEN_ACCOUNTS), null).andExpect(jsonPath("$", hasSize(0)));
        as("camila", get(TABS), null).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("Regresión: la mesa con QR sigue exigiendo comprobante al mesero y cobrarla no la cierra")
    void tableWithQrUnchanged() throws Exception {
        as("admin", post(CASH + "/sessions"), Map.of("openingAmount", 100000)).andExpect(status().isCreated());
        long table = createTable(3);
        String pin = jdbcTemplate.queryForObject("SELECT pin FROM dining_table WHERE id = ?", String.class, table);

        orderRequest("laura", table, null).andExpect(status().isForbidden());
        String resolved = as("laura", post(TABLES + "/resolve"), Map.of("number", 3, "pin", pin))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String pass = json.readTree(resolved).get("tablePass").asString();
        createOrder("laura", table, pass);

        as("camila", post("/api/v1/billing/tables/" + table + "/pay"),
                Map.of("paymentMethod", "CASH", "receivedAmount", 20000)).andExpect(status().isCreated());

        assertThat(jdbcTemplate.queryForObject("SELECT closed_at IS NULL AND kind = 'TABLE' FROM dining_table "
                + "WHERE id = ?", Boolean.class, table)).isTrue();
        as("camila", get(TABLES), null).andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    @DisplayName("CA5 con una cuenta de cliente cobrada, las facturas del turno, los informes, sales.csv y la ocupación funcionan igual")
    void ca5CashAndReportsWithPaidTab() throws Exception {
        as("admin", post(CASH + "/sessions"), Map.of("openingAmount", 100000)).andExpect(status().isCreated());
        long session = count("SELECT id FROM cash_session");
        long table = createTable(1);
        JsonTab tab = openTab("camila", "Ana");
        createOrder("laura", tab.id, null);
        as("camila", post("/api/v1/billing/tables/" + tab.id + "/pay"),
                Map.of("paymentMethod", "TRANSFER", "transferReference", "REF-1")).andExpect(status().isCreated());

        as("admin", get(CASH + "/sessions/" + session + "/reconciliations/TRANSFER/bills"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].tableNumber").value(0));
        as("admin", get("/api/v1/reports/monthly"), null).andExpect(status().isOk());
        String csv = as("admin", get("/api/v1/reports/export/sales.csv"), null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(csv).contains("REF-1");
        as("admin", get("/api/v1/reports/dashboard"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.openAccounts.count").value(0));
        assertThat(table).isPositive();
    }

    // ---------- helpers ----------

    private record JsonTab(long id, long ticket) {
    }

    private JsonTab openTab(String user, String name) throws Exception {
        String body = as(user, post(TABS), Map.of("customerName", name)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return new JsonTab(json.readTree(body).get("id").asLong(), json.readTree(body).get("ticketNumber").asLong());
    }

    private long createTable(int number) throws Exception {
        String body = as("admin", post(TABLES), Map.of("number", number)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asLong();
    }

    private ResultActions orderRequest(String user, long tableId, Object waiterOrCode) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("tableId", tableId);
        body.put("items", List.of(Map.of("productId", wine, "quantity", 1)));
        if (waiterOrCode instanceof Long waiterId) {
            body.put("waiterId", waiterId);
        } else if (waiterOrCode instanceof String code) {
            body.put("tableCode", code);
        }
        return as(user, post(ORDERS), body);
    }

    private long createOrder(String user, long tableId, String code) throws Exception {
        String response = orderRequest(user, tableId, code).andExpect(status().isCreated()).andReturn().getResponse()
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
