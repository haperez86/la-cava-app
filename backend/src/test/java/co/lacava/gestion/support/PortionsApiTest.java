package co.lacava.gestion.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import co.lacava.gestion.inventory.application.InventoryService;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.ObjectMapper;

/** Apoyo de las pruebas de porciones y shots (P8): usuarios con token, reloj fijo y atajos de API y de SQL. */
public abstract class PortionsApiTest extends IntegrationTest {

    protected static final Instant NOW = Instant.parse("2026-03-10T15:00:00Z");
    protected static final LocalDate TODAY = LocalDate.of(2026, 3, 10);

    @Autowired
    protected UserService users;

    @Autowired
    protected InventoryService inventory;

    protected final ObjectMapper json = new ObjectMapper();
    protected final Map<String, String> tokens = new HashMap<>();
    protected long adminId;
    protected long lauraId;

    @BeforeEach
    void setUpPortionsUsers() throws Exception {
        adminId = users.create("admin", "Administrador", "admin123", Role.ADMIN).getId();
        users.create("camila", "Camila Torres", "camila123", Role.CASHIER);
        lauraId = users.create("laura", "Laura Gómez", "laura123", Role.WAITER).getId();
        for (String username : List.of("admin", "camila", "laura")) {
            tokens.put(username, tokenOf(username));
        }
        clock.fixAt(NOW);
    }

    protected ResultActions as(String user, MockHttpServletRequestBuilder request, Object body) throws Exception {
        request.header("Authorization", "Bearer " + tokens.get(user));
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mockMvc.perform(request);
    }

    protected long idOf(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    protected long count(String sql, Object... args) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    protected int availableOf(long lot) {
        return jdbcTemplate.queryForObject("SELECT quantity_available FROM stock_lot WHERE id = ?", Integer.class, lot);
    }

    /** Cuerpo de alta de un producto de la carta; {@code kind} y {@code perPresentation} nulos = sin porciones. */
    protected Map<String, Object> productBody(String name, boolean tracksStock, boolean sellable, String kind,
            Integer perPresentation) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("categoryId", categoryId("Carta"));
        body.put("price", 15000);
        body.put("tracksStock", tracksStock);
        body.put("sellable", sellable);
        if (kind != null) {
            body.put("portionKind", kind);
        }
        if (perPresentation != null) {
            body.put("portionsPerPresentation", perPresentation);
        }
        return body;
    }

    protected long createProduct(Map<String, Object> body) throws Exception {
        return idOf(as("admin", post("/api/v1/products"), body).andExpect(status().isCreated()));
    }

    /** Insumo no vendible contado en porciones o shots. */
    protected long portionIngredient(String name, String kind, int perPresentation) throws Exception {
        return createProduct(productBody(name, true, false, kind, perPresentation));
    }

    /** Insumo no vendible sin porciones (unidad libre, p. ej. g). */
    protected long plainIngredient(String name, String unit) throws Exception {
        Map<String, Object> body = productBody(name, true, false, null, null);
        body.put("controlUnit", unit);
        return createProduct(body);
    }

    /** Entrada de lote por la API; {@code quantity} o {@code presentations} pueden ser nulos. */
    protected ResultActions receive(long productId, Integer quantity, Integer presentations, LocalDate expiresOn)
            throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("productId", productId);
        if (quantity != null) {
            body.put("quantity", quantity);
        }
        if (presentations != null) {
            body.put("presentations", presentations);
        }
        body.put("expiresOn", expiresOn.toString());
        body.put("reason", "Compra");
        return as("admin", post("/api/v1/inventory/lots"), body);
    }

    protected long receiveOk(long productId, Integer quantity, Integer presentations, LocalDate expiresOn)
            throws Exception {
        return idOf(receive(productId, quantity, presentations, expiresOn).andExpect(status().isCreated()));
    }

    /** Σ lotes = Σ movimientos del producto (invariante de existencias); devuelve la suma de lotes. */
    protected long lotSum(long productId) {
        return count("SELECT coalesce(sum(quantity_available), 0) FROM stock_lot WHERE product_id = ?", productId);
    }

    protected long movementSum(long productId) {
        return count("SELECT coalesce(sum(quantity), 0) FROM stock_movement WHERE product_id = ?", productId);
    }

    private String tokenOf(String username) throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", username + "123"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("token").asString();
    }
}
