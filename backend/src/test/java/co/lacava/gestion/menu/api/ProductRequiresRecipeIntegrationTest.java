package co.lacava.gestion.menu.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** D83: marca «requiere receta» en el producto (V23) y sus reglas de edición. */
class ProductRequiresRecipeIntegrationTest extends IntegrationTest {

    private static final String PRODUCTS = "/api/v1/products";
    private static final String SCHEMA = "mig_requires_recipe";
    private static final String NEEDS_UNTRACKED = "La marca «requiere receta» solo aplica a productos sin control de "
            + "existencias: quita el control de existencias o la marca.";
    private static final String NOT_COMBO = "Un combo no puede marcarse como «requiere receta»: se vende por sus "
            + "componentes.";

    @Autowired
    private UserService users;

    @Autowired
    private DataSource dataSource;

    private final ObjectMapper json = new ObjectMapper();
    private String adminToken;

    @BeforeEach
    void setUp() throws Exception {
        users.create("admin", "Administrador", "admin123", Role.ADMIN);
        adminToken = tokenOf("admin");
    }

    @Test
    @DisplayName("CA7 V23 deja requires_recipe=false (default) en lo existente y el CHECK rechaza marca + tracks_stock=true")
    void migrationAddsColumnAndCheck() {
        jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        try {
            Flyway.configure().dataSource(dataSource).schemas(SCHEMA).createSchemas(true)
                    .locations("classpath:db/migration").target("22").load().migrate();
            JdbcTemplate db = new JdbcTemplate(dataSource);
            db.update("INSERT INTO " + SCHEMA + ".category (name) VALUES ('Bebidas')");
            db.update("INSERT INTO " + SCHEMA + ".product (name, category_id, price, created_at, updated_at) "
                    + "VALUES ('Cerveza', 1, 9000, now(), now()), ('Tapa', 1, 12000, now(), now())");
            db.update("UPDATE " + SCHEMA + ".product SET tracks_stock = false WHERE name = 'Tapa'");

            Flyway.configure().dataSource(dataSource).schemas(SCHEMA).locations("classpath:db/migration").load()
                    .migrate();

            assertThat(db.queryForList("SELECT name, price, tracks_stock, requires_recipe FROM " + SCHEMA
                    + ".product ORDER BY id")).extracting(r -> r.get("name"), r -> r.get("requires_recipe"),
                            r -> r.get("tracks_stock")).containsExactly(
                                    org.assertj.core.api.Assertions.tuple("Cerveza", false, true),
                                    org.assertj.core.api.Assertions.tuple("Tapa", false, false));
            assertThatThrownBy(() -> db.update("UPDATE " + SCHEMA
                    + ".product SET requires_recipe = true WHERE name = 'Cerveza'"))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasMessageContaining("ck_product_requires_recipe_untracked");
            db.update("UPDATE " + SCHEMA + ".product SET requires_recipe = true WHERE name = 'Tapa'");
        } finally {
            jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
        }
    }

    @Test
    @DisplayName("CA7 los productos existentes quedan sin marca: el GET devuelve requiresRecipe=false")
    void existingProductsAreUnmarked() throws Exception {
        long tracked = create("Cerveza", true, null);
        long untracked = create("Tapa", false, null);

        for (long id : List.of(tracked, untracked)) {
            assertThat(view(id).get("requiresRecipe").asBoolean()).isFalse();
        }
    }

    @Test
    @DisplayName("CA8 marcar con tracksStock=true (alta y edición) es 422")
    void markWithTrackedStockRejected() throws Exception {
        as(post(PRODUCTS), productBody("Cerveza", true, true)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(NEEDS_UNTRACKED));
        long id = create("Cerveza", true, null);
        as(put(PRODUCTS + "/" + id), productBody("Cerveza", true, true)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(NEEDS_UNTRACKED));
        assertThat(view(id).get("requiresRecipe").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("CA8 activar tracksStock en un producto marcado es 422 y no cambia nada")
    void enablingTrackingOnMarkedRejected() throws Exception {
        long id = create("Tapa", false, true);

        as(put(PRODUCTS + "/" + id), productBody("Tapa", true, null)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(NEEDS_UNTRACKED));
        assertThat(view(id).get("tracksStock").asBoolean()).isFalse();
        assertThat(view(id).get("requiresRecipe").asBoolean()).isTrue();
    }

    @Test
    @DisplayName("CA8 marcar un combo (categoría Combos o con composición) es 422")
    void markingComboRejected() throws Exception {
        Map<String, Object> inCombos = productBody("Combo uno", false, true);
        inCombos.put("categoryId", categoryId("Combos"));
        as(post(PRODUCTS), inCombos).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(NOT_COMBO));

        long part = create("Tapa", false, null);
        long combo = create("Combo dos", false, null);
        as(put(PRODUCTS + "/" + combo + "/combo"),
                Map.of("components", List.of(Map.of("productId", part, "quantity", 1)), "groups", List.of()))
                .andExpect(status().isOk());
        as(put(PRODUCTS + "/" + combo), productBody("Combo dos", false, true))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.detail").value(NOT_COMBO));
    }

    @Test
    @DisplayName("CA8 editar sin enviar el campo conserva la marca; false la quita; crear, editar y borrar la receta no la cambia")
    void markIsKeptAndNotInferred() throws Exception {
        long ingredient = create("Queso", true, null);
        long id = create("Tapa", false, true);

        as(put(PRODUCTS + "/" + id), productBody("Tapa grande", false, null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.requiresRecipe").value(true));

        as(put(PRODUCTS + "/" + id + "/recipe"),
                Map.of("lines", List.of(Map.of("ingredientId", ingredient, "quantity", 2)))).andExpect(status().isOk());
        assertThat(view(id).get("requiresRecipe").asBoolean()).isTrue();
        as(put(PRODUCTS + "/" + id + "/recipe"), Map.of("lines", List.of())).andExpect(status().isOk());
        assertThat(view(id).get("requiresRecipe").asBoolean()).isTrue();

        // Un producto sin marca que recibe receta tampoco se marca solo.
        long other = create("Tabla", false, null);
        as(put(PRODUCTS + "/" + other + "/recipe"),
                Map.of("lines", List.of(Map.of("ingredientId", ingredient, "quantity", 1)))).andExpect(status().isOk());
        assertThat(view(other).get("requiresRecipe").asBoolean()).isFalse();

        as(put(PRODUCTS + "/" + id), productBody("Tapa grande", false, false)).andExpect(status().isOk())
                .andExpect(jsonPath("$.requiresRecipe").value(false));
    }

    // ---------- apoyo ----------

    private Map<String, Object> productBody(String name, boolean tracksStock, Boolean requiresRecipe) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("categoryId", categoryId("Carta"));
        body.put("price", 15000);
        body.put("tracksStock", tracksStock);
        if (requiresRecipe != null) {
            body.put("requiresRecipe", requiresRecipe);
        }
        return body;
    }

    /** Estado vigente del producto (no hay GET por id: se lee del listado). */
    private JsonNode view(long id) throws Exception {
        String page = as(get(PRODUCTS + "?size=100"), null).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
        for (JsonNode node : json.readTree(page).get("content")) {
            if (node.get("id").asLong() == id) {
                return node;
            }
        }
        throw new AssertionError("Producto " + id + " no está en el listado");
    }

    private long create(String name, boolean tracksStock, Boolean requiresRecipe) throws Exception {
        ResultActions result = as(post(PRODUCTS), productBody(name, tracksStock, requiresRecipe))
                .andExpect(status().isCreated());
        return json.readTree(result.andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    private ResultActions as(MockHttpServletRequestBuilder request, Object body) throws Exception {
        request.header("Authorization", "Bearer " + adminToken);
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
