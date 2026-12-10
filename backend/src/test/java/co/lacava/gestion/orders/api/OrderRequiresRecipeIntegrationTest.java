package co.lacava.gestion.orders.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** D83: la marca «requiere receta» bloquea la venta de un producto sin líneas de receta (directo, componente u opción). */
class OrderRequiresRecipeIntegrationTest extends IntegrationTest {

    private static final String ORDERS = "/api/v1/orders";
    private static final Instant NOW = Instant.parse("2026-03-10T15:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 10);

    @Autowired
    private UserService users;

    @Autowired
    private InventoryService inventory;

    private final ObjectMapper json = new ObjectMapper();
    private final Map<String, String> tokens = new HashMap<>();
    private long adminId;
    private long lauraId;
    private long table;
    private long cheese;
    private long cheeseEarly;
    private long cheeseLate;
    private long marked;
    private long plain;

    @BeforeEach
    void setUp() throws Exception {
        adminId = users.create("admin", "Administrador", "admin123", Role.ADMIN).getId();
        users.create("camila", "Camila Torres", "camila123", Role.CASHIER);
        lauraId = users.create("laura", "Laura Gómez", "laura123", Role.WAITER).getId();
        for (String username : List.of("admin", "camila", "laura")) {
            tokens.put(username, tokenOf(username));
        }
        clock.fixAt(NOW);
        table = idOf(as("admin", post("/api/v1/tables"), Map.of("number", 1)));
        cheese = product("Queso", "g", true, false, false);
        cheeseEarly = inventory.receiveLot(cheese, 10, TODAY.plusDays(5), null, adminId).id();
        cheeseLate = inventory.receiveLot(cheese, 100, TODAY.plusDays(30), null, adminId).id();
        marked = product("Tapa marcada", null, false, true, true);
        plain = product("Preparación libre", null, false, true, false);
        jdbcTemplate.update("DELETE FROM stock_movement");
    }

    @Test
    @DisplayName("CA1 marcada con receta válida: venta directa 201 y descuenta insumos como siempre")
    void markedWithRecipeSells() throws Exception {
        recipe(marked, line(cheese, 4));

        createOrder(item(marked, 3));   // 12 g: 10 del lote que vence antes y 2 del otro

        assertThat(availableOf(cheeseEarly)).isZero();
        assertThat(availableOf(cheeseLate)).isEqualTo(98);
        assertThat(count("SELECT count(*) FROM stock_movement WHERE type = 'SALE'")).isEqualTo(2);
    }

    @Test
    @DisplayName("CA2 marcada sin receta: 422 con el mensaje en español, sin pedido ni movimientos")
    void markedWithoutRecipeRejected() throws Exception {
        as("admin", post(ORDERS), body(List.of(item(marked, 1)))).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail")
                        .value("«Tapa marcada» requiere receta y no tiene una configurada: no se puede vender."));

        assertNothingSaved();
    }

    @Test
    @DisplayName("CA3 marcada cuya receta se elimina: deja de venderse (422) hasta tener receta de nuevo; borrar la receta sigue permitido")
    void recipeRemovedBlocksSale() throws Exception {
        recipe(marked, line(cheese, 4));
        createOrder(item(marked, 1));
        long movements = count("SELECT count(*) FROM stock_movement");

        recipe(marked);   // PUT con lines = [] sigue siendo válido
        as("admin", post(ORDERS), body(List.of(item(marked, 1)))).andExpect(status().isUnprocessableContent());
        assertThat(count("SELECT count(*) FROM customer_order")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM stock_movement")).isEqualTo(movements);

        recipe(marked, line(cheese, 1));
        createOrder(item(marked, 1));
        assertThat(count("SELECT count(*) FROM customer_order")).isEqualTo(2);
    }

    @Test
    @DisplayName("CA4 producto sin marca y sin receta (directo): 201 como hoy, sin consumo")
    void unmarkedWithoutRecipeSells() throws Exception {
        createOrder(item(plain, 2));

        assertThat(count("SELECT count(*) FROM stock_movement WHERE type = 'SALE'")).isZero();
        assertThat(count("SELECT count(*) FROM customer_order")).isEqualTo(1);
    }

    @Test
    @DisplayName("CA5 opción elegida: sin receta 422 nombrando el combo; con receta 201; la opción no elegida sin receta no bloquea")
    void markedChosenOption() throws Exception {
        long otherMarked = product("Otra marcada", null, false, true, true);
        long combo = product("Combo elige", null, false, true, false);
        JsonNode composition = combo(combo, List.of(), List.of(group("Tapa", opt(marked), opt(otherMarked))));
        long groupId = composition.get("groups").get(0).get("id").asLong();
        recipe(otherMarked, line(cheese, 1));

        as("admin", post(ORDERS), body(List.of(item(combo, 1, sel(groupId, marked)))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("No se puede pedir «Combo elige»: «Tapa marcada» requiere "
                        + "receta y no tiene una configurada."));
        assertNothingSaved();

        // La opción sin receta no se eligió: no bloquea.
        createOrder(item(combo, 1, sel(groupId, otherMarked)));
        assertThat(availableOf(cheeseEarly)).isEqualTo(9);

        recipe(marked, line(cheese, 2));
        createOrder(item(combo, 1, sel(groupId, marked)));
        assertThat(availableOf(cheeseEarly)).isEqualTo(7);
    }

    @Test
    @DisplayName("CA6 componente fijo: sin receta 422 nombrando el combo; con receta 201")
    void markedFixedComponent() throws Exception {
        long combo = product("Combo fijo", null, false, true, false);
        combo(combo, List.of(comp(marked, 2)), List.of());

        as("admin", post(ORDERS), body(List.of(item(combo, 1, null))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("No se puede pedir «Combo fijo»: «Tapa marcada» requiere "
                        + "receta y no tiene una configurada."));
        assertNothingSaved();

        recipe(marked, line(cheese, 3));
        createOrder(item(combo, 1, null));
        assertThat(availableOf(cheeseEarly)).isEqualTo(4);   // 2 × 3 g
    }

    @Test
    @DisplayName("CA7 histórico: un pedido anterior a quitar la receta sigue legible y su cancelación devuelve los mismos lotes")
    void historicOrderKeepsWorkingAfterRecipeRemoved() throws Exception {
        recipe(marked, line(cheese, 4));
        long order = idOf(as("admin", post(ORDERS), body(List.of(item(marked, 4)))).andExpect(status().isCreated()));
        assertThat(availableOf(cheeseEarly)).isZero();      // 16 g: 10 + 6
        assertThat(availableOf(cheeseLate)).isEqualTo(94);

        recipe(marked);   // se quita la receta después de vender
        as("admin", get(ORDERS + "/" + order), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].productId").value(marked));

        as("camila", post(ORDERS + "/" + order + "/cancel"), Map.of("reason", "Cliente se fue"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));

        assertThat(availableOf(cheeseEarly)).isEqualTo(10);
        assertThat(availableOf(cheeseLate)).isEqualTo(100);
        assertThat(jdbcTemplate.queryForList("""
                SELECT lot_id, quantity FROM stock_movement WHERE type = 'ORDER_CANCEL_RETURN' ORDER BY lot_id"""))
                .extracting(r -> ((Number) r.get("lot_id")).longValue(), r -> ((Number) r.get("quantity")).intValue())
                .containsExactly(tuple(cheeseEarly, 10), tuple(cheeseLate, 6));
    }

    @Test
    @DisplayName("CA9 GET /combos/{id}/options: la opción marcada sin receta sale orderable=false y con receta true")
    void optionsFlagMarkedWithoutRecipe() throws Exception {
        long combo = product("Combo opciones", null, false, true, false);
        combo(combo, List.of(), List.of(group("Tapa", opt(marked), opt(plain))));

        as("admin", get("/api/v1/combos/" + combo + "/options"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[0].options[0].productId").value(marked))
                .andExpect(jsonPath("$.groups[0].options[0].orderable").value(false))
                .andExpect(jsonPath("$.groups[0].options[1].productId").value(plain))
                .andExpect(jsonPath("$.groups[0].options[1].orderable").value(true));

        recipe(marked, line(cheese, 1));
        as("admin", get("/api/v1/combos/" + combo + "/options"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[0].options[0].orderable").value(true));
    }

    // ---------- apoyo ----------

    private void assertNothingSaved() {
        assertThat(count("SELECT count(*) FROM customer_order")).isZero();
        assertThat(count("SELECT count(*) FROM order_item")).isZero();
        assertThat(count("SELECT count(*) FROM order_item_selection")).isZero();
        assertThat(count("SELECT count(*) FROM order_item_lot")).isZero();
        assertThat(count("SELECT count(*) FROM stock_movement")).isZero();
        assertThat(availableOf(cheeseEarly)).isEqualTo(10);
        assertThat(availableOf(cheeseLate)).isEqualTo(100);
    }

    private long createOrder(Map<String, Object> item) throws Exception {
        return idOf(as("admin", post(ORDERS), body(List.of(item))).andExpect(status().isCreated()));
    }

    private Map<String, Object> body(List<Map<String, Object>> items) {
        Map<String, Object> body = new HashMap<>();
        body.put("tableId", table);
        body.put("waiterId", lauraId);
        body.put("items", items);
        return body;
    }

    private static Map<String, Object> item(long productId, int quantity) {
        return item(productId, quantity, null);
    }

    private static Map<String, Object> item(long productId, int quantity, Map<String, Object> selection) {
        Map<String, Object> item = new HashMap<>();
        item.put("productId", productId);
        item.put("quantity", quantity);
        if (selection != null) {
            item.put("selections", new ArrayList<>(List.of(selection)));
        }
        return item;
    }

    private static Map<String, Object> sel(long groupId, long productId) {
        return Map.of("groupId", groupId, "productId", productId);
    }

    private JsonNode combo(long comboId, List<?> components, List<?> groups) throws Exception {
        String response = as("admin", put("/api/v1/products/" + comboId + "/combo"),
                Map.of("components", components, "groups", groups)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString();
        return json.readTree(response);
    }

    private static Map<String, Object> comp(long productId, int quantity) {
        return Map.of("productId", productId, "quantity", quantity);
    }

    private static Map<String, Object> opt(long productId) {
        return Map.of("productId", productId, "active", true);
    }

    @SafeVarargs
    private static Map<String, Object> group(String name, Map<String, Object>... options) {
        return Map.of("name", name, "options", new ArrayList<>(List.of(options)));
    }

    private long product(String name, String unit, boolean tracksStock, boolean sellable, boolean requiresRecipe)
            throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("categoryId", categoryId("Carta"));
        body.put("price", 15000);
        body.put("tracksStock", tracksStock);
        body.put("sellable", sellable);
        if (requiresRecipe) {
            body.put("requiresRecipe", true);
        }
        if (unit != null) {
            body.put("controlUnit", unit);
        }
        return idOf(as("admin", post("/api/v1/products"), body).andExpect(status().isCreated()));
    }

    @SafeVarargs
    private void recipe(long productId, Map<String, Object>... lines) throws Exception {
        as("admin", put("/api/v1/products/" + productId + "/recipe"), Map.of("lines", List.of(lines)))
                .andExpect(status().isOk());
    }

    private static Map<String, Object> line(long ingredientId, int quantity) {
        return Map.of("ingredientId", ingredientId, "quantity", quantity);
    }

    private int availableOf(long lot) {
        return jdbcTemplate.queryForObject("SELECT quantity_available FROM stock_lot WHERE id = ?", Integer.class, lot);
    }

    private long count(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    private long idOf(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    private ResultActions as(String user, MockHttpServletRequestBuilder request, Object body) throws Exception {
        request.header("Authorization", "Bearer " + tokens.get(user));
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
