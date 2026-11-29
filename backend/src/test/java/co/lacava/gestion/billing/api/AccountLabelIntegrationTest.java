package co.lacava.gestion.billing.api;

import static org.assertj.core.api.Assertions.assertThat;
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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import co.lacava.gestion.inventory.application.InventoryService;
import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.ObjectMapper;

/** LCV-HU-39: la cuenta ("Nombre · Ticket N" o "Mesa N") en factura, facturas de hoy, conciliación, informes y CSV. */
class AccountLabelIntegrationTest extends IntegrationTest {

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
    @DisplayName("CA1 la factura de una cuenta de cliente trae accountLabel 'Nombre · Ticket N' al cobrar y al reimprimir; en mesa fija, 'Mesa N'")
    void ca1BillCarriesAccountLabel() throws Exception {
        openCash();
        JsonTab tab = openTab("camila", "Ana Pérez");
        createOrder("laura", tab.id, null);
        String number = pay(tab.id, "CASH", null);
        String label = "Ana Pérez · Ticket " + tab.ticket;

        as("camila", get(BILLS + "/" + number), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.accountLabel").value(label)).andExpect(jsonPath("$.tableNumber").value(0));

        long table = createTable(4);
        orderRequest("camila", table, lauraId).andExpect(status().isCreated());
        String tableBill = pay(table, "CASH", null);
        as("camila", get(BILLS + "/" + tableBill), null).andExpect(jsonPath("$.accountLabel").value("Mesa 4"))
                .andExpect(jsonPath("$.tableNumber").value(4));
    }

    @Test
    @DisplayName("CA1 la respuesta del cobro ya trae accountLabel de la cuenta de cliente")
    void ca1PayResponseCarriesLabel() throws Exception {
        openCash();
        JsonTab tab = openTab("camila", "Luis");
        createOrder("laura", tab.id, null);

        as("camila", post("/api/v1/billing/tables/" + tab.id + "/pay"), Map.of("paymentMethod", "CASH",
                "receivedAmount", 20000)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.accountLabel").value("Luis · Ticket " + tab.ticket));
    }

    @Test
    @DisplayName("CA2 facturas de hoy, conciliación, informe y sales.csv muestran la cuenta; las de mesa fija siguen con 'Mesa N'")
    void ca2ListsReportsAndCsv() throws Exception {
        long session = openCash();
        JsonTab tab = openTab("camila", "Ana");
        createOrder("laura", tab.id, null);
        String tabBill = pay(tab.id, "TRANSFER", "REF-TAB");
        long table = createTable(4);
        orderRequest("camila", table, lauraId).andExpect(status().isCreated());
        String tableBill = pay(table, "TRANSFER", "REF-MESA");
        String label = "Ana · Ticket " + tab.ticket;

        as("camila", get(BILLS), null).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.number=='" + tabBill + "')].accountLabel").value(label))
                .andExpect(jsonPath("$[?(@.number=='" + tableBill + "')].accountLabel").value("Mesa 4"))
                .andExpect(jsonPath("$[?(@.number=='" + tabBill + "')].tableNumber").value(0));
        as("admin", get(CASH + "/sessions/" + session + "/reconciliations/TRANSFER/bills"), null)
                .andExpect(jsonPath("$.content[?(@.number=='" + tabBill + "')].accountLabel").value(label))
                .andExpect(jsonPath("$.content[?(@.number=='" + tableBill + "')].accountLabel").value("Mesa 4"));
        as("admin", get("/api/v1/reports/monthly"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.bills[?(@.number=='" + tabBill + "')].accountLabel").value(label))
                .andExpect(jsonPath("$.bills[?(@.number=='" + tableBill + "')].accountLabel").value("Mesa 4"));
        String csv = as("admin", get("/api/v1/reports/export/sales.csv"), null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(csv).contains("Factura;Fecha;Cuenta;Mesero(s)")
                .contains(tabBill + ";").contains(";" + label + ";").contains(";Mesa 4;");
    }

    // ---------- helpers ----------

    private static final String BILLS = "/api/v1/billing/bills";

    private long openCash() throws Exception {
        as("admin", post(CASH + "/sessions"), Map.of("openingAmount", 100000)).andExpect(status().isCreated());
        return count("SELECT id FROM cash_session");
    }

    private String pay(long tableId, String method, String reference) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("paymentMethod", method);
        if ("CASH".equals(method)) {
            body.put("receivedAmount", 50000);
        } else {
            body.put("transferReference", reference);
        }
        String response = as("camila", post("/api/v1/billing/tables/" + tableId + "/pay"), body)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("number").asString();
    }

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
