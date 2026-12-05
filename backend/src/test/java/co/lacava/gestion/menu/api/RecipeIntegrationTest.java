package co.lacava.gestion.menu.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.ObjectMapper;

/** P6 (S1-S3): API de recetas, solo ADMIN, con sus validaciones 422. */
class RecipeIntegrationTest extends IntegrationTest {

    private static final String PRODUCTS = "/api/v1/products";

    @Autowired
    private UserService users;

    private final ObjectMapper json = new ObjectMapper();
    private String adminToken;
    private String waiterToken;
    private long mozzarella;
    private long guaro;
    private long board;

    @BeforeEach
    void setUp() throws Exception {
        users.create("admin", "Administrador", "admin123", Role.ADMIN);
        users.create("laura", "Laura Gómez", "laura123", Role.WAITER);
        adminToken = tokenOf("admin");
        waiterToken = tokenOf("laura");
        mozzarella = create("Mozzarella", "g", true, false);
        guaro = create("Guaro", "ml", true, false);
        board = create("Mini tabla", null, false, true);
    }

    @Test
    @DisplayName("S3 PUT guarda la receta y GET la devuelve con nombre y unidad del insumo; sin receta devuelve lista vacía")
    void putThenGet() throws Exception {
        as(adminToken, get(PRODUCTS + "/" + board + "/recipe"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.lines.length()").value(0));

        as(adminToken, put(PRODUCTS + "/" + board + "/recipe"), lines(line(mozzarella, 60), line(guaro, 30)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId").value(board))
                .andExpect(jsonPath("$.lines[0].ingredientId").value(mozzarella))
                .andExpect(jsonPath("$.lines[0].ingredientName").value("Mozzarella"))
                .andExpect(jsonPath("$.lines[0].unit").value("g"))
                .andExpect(jsonPath("$.lines[0].quantity").value(60))
                .andExpect(jsonPath("$.lines[1].ingredientId").value(guaro));
        as(adminToken, get(PRODUCTS + "/" + board + "/recipe"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.lines.length()").value(2));
    }

    @Test
    @DisplayName("S3 PUT reemplaza todas las líneas y una lista vacía quita la receta")
    void putReplacesAndEmptyRemoves() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + board + "/recipe"), lines(line(mozzarella, 60), line(guaro, 30)))
                .andExpect(status().isOk());
        as(adminToken, put(PRODUCTS + "/" + board + "/recipe"), lines(line(guaro, 45))).andExpect(status().isOk())
                .andExpect(jsonPath("$.lines.length()").value(1))
                .andExpect(jsonPath("$.lines[0].quantity").value(45));
        assertThat(count("SELECT count(*) FROM recipe_line")).isEqualTo(1);

        as(adminToken, put(PRODUCTS + "/" + board + "/recipe"), lines()).andExpect(status().isOk())
                .andExpect(jsonPath("$.lines.length()").value(0));
        assertThat(count("SELECT count(*) FROM recipe_line")).isZero();
    }

    @Test
    @DisplayName("S3 solo ADMIN: el mesero recibe 403 en GET y PUT; sin sesión 401; producto inexistente 404")
    void adminOnly() throws Exception {
        as(waiterToken, get(PRODUCTS + "/" + board + "/recipe"), null).andExpect(status().isForbidden());
        as(waiterToken, put(PRODUCTS + "/" + board + "/recipe"), lines(line(guaro, 1))).andExpect(status().isForbidden());
        mockMvc.perform(get(PRODUCTS + "/" + board + "/recipe")).andExpect(status().isUnauthorized());
        as(adminToken, get(PRODUCTS + "/9999/recipe"), null).andExpect(status().isNotFound());
        as(adminToken, put(PRODUCTS + "/9999/recipe"), lines(line(guaro, 1))).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("S2 insumo inexistente → 422 y no guarda nada")
    void unknownIngredient() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + board + "/recipe"), lines(line(9999, 1)))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.detail").value("El insumo no existe."));
        assertThat(count("SELECT count(*) FROM recipe_line")).isZero();
    }

    @Test
    @DisplayName("S2 insumo sin control de existencias → 422")
    void ingredientWithoutTracking() throws Exception {
        long combo = create("Combo", null, false, true);
        as(adminToken, put(PRODUCTS + "/" + board + "/recipe"), lines(line(combo, 1)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("«Combo» no controla existencias: solo un producto que las controle puede ser insumo."));
    }

    @Test
    @DisplayName("S2 la preparación no puede ser su propio insumo → 422")
    void selfIngredient() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + board + "/recipe"), lines(line(board, 1)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Un producto no puede ser insumo de su propia receta."));
    }

    @Test
    @DisplayName("S2 un insumo con receta propia → 422 (recetas planas)")
    void flatRecipesOnly() throws Exception {
        // Un insumo no puede tener receta: se fuerza el estado por SQL porque el exclusión receta/stock lo impide por API.
        jdbcTemplate.update("INSERT INTO recipe_line (product_id, ingredient_id, quantity) VALUES (?, ?, 5)", mozzarella,
                guaro);
        as(adminToken, put(PRODUCTS + "/" + board + "/recipe"), lines(line(mozzarella, 1)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("«Mozzarella» tiene receta propia: no se admiten recetas dentro de recetas."));
    }

    @Test
    @DisplayName("S2 preparación con tracks_stock=true no admite receta → 422")
    void preparationMustNotTrackStock() throws Exception {
        long tracked = create("Cerveza", "unidad", true, true);
        as(adminToken, put(PRODUCTS + "/" + tracked + "/recipe"), lines(line(mozzarella, 1)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(
                        "Un producto que controla existencias no admite receta: desactiva primero el control de existencias."));
    }

    @Test
    @DisplayName("S2 cantidad <= 0 → 422; insumo repetido → 422")
    void invalidQuantityAndDuplicates() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + board + "/recipe"), lines(line(mozzarella, 0)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La cantidad del insumo debe ser un entero mayor que 0."));
        as(adminToken, put(PRODUCTS + "/" + board + "/recipe"), lines(line(mozzarella, -3)))
                .andExpect(status().isUnprocessableContent());
        as(adminToken, put(PRODUCTS + "/" + board + "/recipe"), lines(line(mozzarella, 2), line(mozzarella, 3)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El insumo «Mozzarella» está repetido en la receta."));
        assertThat(count("SELECT count(*) FROM recipe_line")).isZero();
    }

    @Test
    @DisplayName("S2 una validación fallida no altera la receta existente")
    void failedPutKeepsExistingRecipe() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + board + "/recipe"), lines(line(guaro, 30))).andExpect(status().isOk());
        as(adminToken, put(PRODUCTS + "/" + board + "/recipe"), lines(line(mozzarella, 0)))
                .andExpect(status().isUnprocessableContent());
        as(adminToken, get(PRODUCTS + "/" + board + "/recipe"), null)
                .andExpect(jsonPath("$.lines.length()").value(1)).andExpect(jsonPath("$.lines[0].quantity").value(30));
    }

    @Test
    @DisplayName("S2 activar tracks_stock en un producto con receta → 422; sin receta sigue permitido")
    void enablingTrackingWithRecipeIsRejected() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + board + "/recipe"), lines(line(guaro, 30))).andExpect(status().isOk());
        Map<String, Object> body = productBody("Mini tabla", null, true, true);
        as(adminToken, put(PRODUCTS + "/" + board), body).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(
                        "Un producto con receta no puede controlar existencias: quita primero la receta."));
        assertThat(count("SELECT count(*) FROM product WHERE id = " + board + " AND tracks_stock")).isZero();

        as(adminToken, put(PRODUCTS + "/" + board + "/recipe"), lines()).andExpect(status().isOk());
        as(adminToken, put(PRODUCTS + "/" + board), body).andExpect(status().isOk())
                .andExpect(jsonPath("$.tracksStock").value(true));
    }

    @Test
    @DisplayName("S2 desactivar tracks_stock en un insumo de una receta → 422; sin receta sigue permitido")
    void disablingTrackingOfIngredientInRecipeIsRejected() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + board + "/recipe"), lines(line(guaro, 30))).andExpect(status().isOk());
        Map<String, Object> body = productBody("Guaro", "ml", false, false);
        as(adminToken, put(PRODUCTS + "/" + guaro), body).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Este producto es insumo de una receta: quítalo de las recetas "
                        + "antes de desactivar el control de existencias."));
        assertThat(count("SELECT count(*) FROM product WHERE id = " + guaro + " AND tracks_stock")).isEqualTo(1);

        as(adminToken, put(PRODUCTS + "/" + board + "/recipe"), lines()).andExpect(status().isOk());
        as(adminToken, put(PRODUCTS + "/" + guaro), body).andExpect(status().isOk())
                .andExpect(jsonPath("$.tracksStock").value(false));
    }

    @Test
    @DisplayName("S1 la tabla recipe_line impide líneas repetidas, cantidad <= 0 y un producto como su propio insumo")
    void tableConstraints() {
        jdbcTemplate.update("INSERT INTO recipe_line (product_id, ingredient_id, quantity) VALUES (?, ?, 5)", board, guaro);
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbcTemplate.update("INSERT INTO recipe_line (product_id, ingredient_id, quantity) VALUES (?, ?, 5)",
                        board, guaro));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbcTemplate.update("INSERT INTO recipe_line (product_id, ingredient_id, quantity) VALUES (?, ?, 0)",
                        board, mozzarella));
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbcTemplate.update("INSERT INTO recipe_line (product_id, ingredient_id, quantity) VALUES (?, ?, 5)",
                        board, board));
    }

    // ---------- apoyo ----------

    private Map<String, Object> productBody(String name, String unit, boolean tracksStock, boolean sellable) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("categoryId", categoryId("Carta"));
        body.put("price", 15000);
        body.put("tracksStock", tracksStock);
        body.put("sellable", sellable);
        if (unit != null) {
            body.put("controlUnit", unit);
        }
        return body;
    }

    private long create(String name, String unit, boolean tracksStock, boolean sellable) throws Exception {
        String response = as(adminToken, post(PRODUCTS), productBody(name, unit, tracksStock, sellable))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("id").asLong();
    }

    private static Map<String, Object> line(long ingredientId, int quantity) {
        return Map.of("ingredientId", ingredientId, "quantity", quantity);
    }

    private static Map<String, Object> lines(Map<String, Object>... lines) {
        return Map.of("lines", List.of(lines));
    }

    private long count(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    private ResultActions as(String token, MockHttpServletRequestBuilder request, Object body) throws Exception {
        request.header("Authorization", "Bearer " + token);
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
