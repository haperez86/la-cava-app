package co.lacava.gestion.menu.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.ObjectMapper;

/** P7 Ola 1: configuración de combos (componentes fijos y grupos de opciones), solo ADMIN, con sus reglas 422. */
class ComboIntegrationTest extends IntegrationTest {

    private static final String PRODUCTS = "/api/v1/products";

    @Autowired
    private UserService users;

    private final ObjectMapper json = new ObjectMapper();
    private String adminToken;
    private String waiterToken;
    private String cashierToken;
    private long combo;
    private long combo2;
    private long board;
    private long beer;
    private long soda;
    private long guaro;
    private long input;

    @BeforeEach
    void setUp() throws Exception {
        users.create("admin", "Administrador", "admin123", Role.ADMIN);
        users.create("laura", "Laura Gómez", "laura123", Role.WAITER);
        users.create("caja", "Caja Uno", "caja1234", Role.CASHIER);
        adminToken = tokenOf("admin");
        waiterToken = tokenOf("laura");
        cashierToken = tokenOf("caja");
        combo = create("Combo parrilla", null, false, true);
        combo2 = create("Combo pareja", null, false, true);
        board = create("Tabla mixta", null, false, true);
        beer = create("Cerveza", "unidad", true, true);
        soda = create("Gaseosa", "unidad", true, true);
        guaro = create("Guaro", "ml", true, false);
        input = guaro;
    }

    @Test
    @DisplayName("PUT guarda componentes fijos y grupos con varias opciones; GET los devuelve con nombres")
    void putThenGet() throws Exception {
        as(adminToken, get(PRODUCTS + "/" + combo + "/combo"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.components.length()").value(0))
                .andExpect(jsonPath("$.groups.length()").value(0));

        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"),
                body(List.of(comp(board, 2)), List.of(group("Elige tu bebida", opt(beer, null), opt(soda, false)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components[0].productId").value(board))
                .andExpect(jsonPath("$.components[0].productName").value("Tabla mixta"))
                .andExpect(jsonPath("$.components[0].quantity").value(2))
                .andExpect(jsonPath("$.groups[0].name").value("Elige tu bebida"))
                .andExpect(jsonPath("$.groups[0].options.length()").value(2))
                .andExpect(jsonPath("$.groups[0].options[0].productName").value("Cerveza"))
                .andExpect(jsonPath("$.groups[0].options[0].active").value(true))
                .andExpect(jsonPath("$.groups[0].options[1].active").value(false));
        as(adminToken, get(PRODUCTS + "/" + combo + "/combo"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.components.length()").value(1))
                .andExpect(jsonPath("$.groups[0].id").isNumber())
                .andExpect(jsonPath("$.groups[0].options.length()").value(2));
    }

    @Test
    @DisplayName("PUT reemplaza toda la configuración y listas vacías la quitan")
    void putReplacesAndEmptyRemoves() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"),
                body(List.of(comp(board, 1)), List.of(group("Bebida", opt(beer, true))))).andExpect(status().isOk());
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"),
                body(List.of(comp(beer, 3)), List.of(group("Otra", opt(soda, true)), group("Bebida", opt(beer, true)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.length()").value(1))
                .andExpect(jsonPath("$.components[0].productId").value(beer))
                .andExpect(jsonPath("$.groups.length()").value(2));
        assertThat(count("SELECT count(*) FROM combo_component")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM combo_option_group")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM combo_option")).isEqualTo(2);

        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(), List.of())).andExpect(status().isOk())
                .andExpect(jsonPath("$.components.length()").value(0))
                .andExpect(jsonPath("$.groups.length()").value(0));
        assertThat(count("SELECT count(*) FROM combo_component")).isZero();
        assertThat(count("SELECT count(*) FROM combo_option_group")).isZero();
        assertThat(count("SELECT count(*) FROM combo_option")).isZero();
    }

    @Test
    @DisplayName("Una preparación puede referenciarse desde dos combos (reutilización); el mismo producto puede estar en grupos distintos")
    void sharedPreparationAcrossCombos() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(comp(board, 1)), List.of()))
                .andExpect(status().isOk());
        as(adminToken, put(PRODUCTS + "/" + combo2 + "/combo"),
                body(List.of(comp(board, 2)), List.of(group("A", opt(beer, true)), group("B", opt(beer, true)))))
                .andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM combo_component WHERE component_id = " + board)).isEqualTo(2);
    }

    @Test
    @DisplayName("El componente no necesita receta ni existencias (sin receta se vende sin descontar)")
    void componentWithoutRecipeOrStock() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(comp(board, 1)), List.of()))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Combo con tracks_stock=true → 422")
    void comboMustNotTrackStock() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + beer + "/combo"), body(List.of(comp(board, 1)), List.of()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Un producto que controla existencias no puede ser un combo: "
                        + "desactiva primero el control de existencias."));
        assertThat(count("SELECT count(*) FROM combo_component")).isZero();
    }

    @Test
    @DisplayName("Componente u opción que no es vendible (insumo suelto) → 422")
    void notSellableRejected() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(comp(input, 1)), List.of()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("«Guaro» no es un producto vendible: "
                        + "un insumo suelto no puede ser componente ni opción de un combo."));
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(), List.of(group("G", opt(input, true)))))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    @DisplayName("Componente inexistente → 422; combo inexistente → 404")
    void unknownProducts() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(comp(9999, 1)), List.of()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El producto del combo no existe."));
        as(adminToken, put(PRODUCTS + "/9999/combo"), body(List.of(comp(board, 1)), List.of()))
                .andExpect(status().isNotFound());
        as(adminToken, get(PRODUCTS + "/9999/combo"), null).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Un combo no puede incluirse a sí mismo (componente u opción) → 422")
    void selfReference() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(comp(combo, 1)), List.of()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Un combo no puede incluirse a sí mismo."));
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(), List.of(group("G", opt(combo, true)))))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    @DisplayName("Componentes repetidos → 422; opción repetida en el mismo grupo → 422")
    void duplicates() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(comp(board, 1), comp(board, 2)), List.of()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("«Tabla mixta» está repetido entre los componentes del combo."));
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"),
                body(List.of(), List.of(group("G", opt(beer, true), opt(beer, true)))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("«Cerveza» está repetido en el grupo «G»."));
    }

    @Test
    @DisplayName("Un componente u opción que ya es combo → 422 (profundidad máxima 2)")
    void componentCannotBeCombo() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + combo2 + "/combo"), body(List.of(comp(board, 1)), List.of()))
                .andExpect(status().isOk());
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(comp(combo2, 1)), List.of()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("«Combo pareja» es un combo: no se admiten combos dentro de combos."));
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(), List.of(group("G", opt(combo2, true)))))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    @DisplayName("Convertir en combo un producto que es componente de otro combo → 422")
    void componentCannotBecomeCombo() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(comp(board, 1)), List.of()))
                .andExpect(status().isOk());
        as(adminToken, put(PRODUCTS + "/" + board + "/combo"), body(List.of(comp(beer, 1)), List.of()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Este producto es componente u opción de otro combo: "
                        + "quítalo de esos combos antes de convertirlo en combo."));
    }

    @Test
    @DisplayName("Grupo sin opciones → 422; nombre vacío, demasiado largo o repetido → 422")
    void groupRules() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(), List.of(group("G"))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Cada grupo de opciones debe tener al menos una opción."));
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(), List.of(group("  ", opt(beer, true)))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El nombre del grupo de opciones es obligatorio."));
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"),
                body(List.of(), List.of(group("x".repeat(61), opt(beer, true)))))
                .andExpect(status().isUnprocessableContent());
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"),
                body(List.of(), List.of(group("Bebida", opt(beer, true)), group("bebida", opt(soda, true)))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El grupo «bebida» está repetido en el combo."));
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"),
                body(List.of(), List.of(group("x".repeat(60), opt(beer, true))))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Cantidad 0, negativa o mayor que 100000 → 422; cantidad faltante → 400 con errors[]")
    void quantityRules() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(comp(board, 0)), List.of()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La cantidad del componente debe ser un entero mayor que 0."));
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(comp(board, -1)), List.of()))
                .andExpect(status().isUnprocessableContent());
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(comp(board, 100_001)), List.of()))
                .andExpect(status().isUnprocessableContent());
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(comp(board, 100_000)), List.of()))
                .andExpect(status().isOk());
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"),
                body(List.of(Map.of("productId", board)), List.of())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").isArray());
    }

    @Test
    @DisplayName("Falta de campo (components o groups) → 400 con errors[]")
    void missingFields() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), Map.of("components", List.of()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors").isArray());
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), Map.of("groups", List.of()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors").isArray());
    }

    @Test
    @DisplayName("Una validación fallida no altera la composición existente")
    void failedPutKeepsExisting() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(comp(board, 1)), List.of()))
                .andExpect(status().isOk());
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(comp(board, 0)), List.of()))
                .andExpect(status().isUnprocessableContent());
        as(adminToken, get(PRODUCTS + "/" + combo + "/combo"), null)
                .andExpect(jsonPath("$.components.length()").value(1))
                .andExpect(jsonPath("$.components[0].quantity").value(1));
    }

    @Test
    @DisplayName("Exclusión: un combo con receta propia no admite composición → 422")
    void comboWithRecipeCannotHaveComposition() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + combo + "/recipe"),
                Map.of("lines", List.of(Map.of("ingredientId", beer, "quantity", 1)))).andExpect(status().isOk());
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(comp(board, 1)), List.of()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail")
                        .value("Un producto con receta no puede ser un combo: quita primero la receta."));
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(), List.of())).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Exclusión: guardar receta en un combo con composición → 422; quitar la receta (vacía) sí se permite")
    void recipeOnComboWithCompositionRejected() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(comp(board, 1)), List.of()))
                .andExpect(status().isOk());
        as(adminToken, put(PRODUCTS + "/" + combo + "/recipe"),
                Map.of("lines", List.of(Map.of("ingredientId", beer, "quantity", 1))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Un combo con componentes u opciones no admite receta: "
                        + "quita primero la composición del combo."));
        assertThat(count("SELECT count(*) FROM recipe_line")).isZero();
        as(adminToken, put(PRODUCTS + "/" + combo + "/recipe"), Map.of("lines", List.of())).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Activar tracks_stock en un producto con composición → 422; sin composición sigue permitido")
    void enablingTrackingWithCompositionRejected() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(), List.of(group("G", opt(beer, true)))))
                .andExpect(status().isOk());
        Map<String, Object> bodyTracked = productBody("Combo parrilla", null, true, true);
        as(adminToken, put(PRODUCTS + "/" + combo), bodyTracked).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Un combo con componentes u opciones no puede controlar "
                        + "existencias: quita primero la composición."));
        assertThat(count("SELECT count(*) FROM product WHERE id = " + combo + " AND tracks_stock")).isZero();

        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(), List.of())).andExpect(status().isOk());
        as(adminToken, put(PRODUCTS + "/" + combo), bodyTracked).andExpect(status().isOk())
                .andExpect(jsonPath("$.tracksStock").value(true));
    }

    @Test
    @DisplayName("Permisos: 403 a CASHIER y WAITER, 401 sin token")
    void adminOnly() throws Exception {
        for (String token : List.of(waiterToken, cashierToken)) {
            as(token, get(PRODUCTS + "/" + combo + "/combo"), null).andExpect(status().isForbidden());
            as(token, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(), List.of())).andExpect(status().isForbidden());
        }
        mockMvc.perform(get(PRODUCTS + "/" + combo + "/combo")).andExpect(status().isUnauthorized());
        mockMvc.perform(put(PRODUCTS + "/" + combo + "/combo").contentType(MediaType.APPLICATION_JSON)
                .content("{\"components\":[],\"groups\":[]}")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /products expone comboConfigured; false en productos sin composición y tras vaciarla")
    void comboConfiguredFlag() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(), List.of(group("G", opt(beer, true)))))
                .andExpect(status().isOk());
        as(adminToken, put(PRODUCTS + "/" + combo2 + "/combo"), body(List.of(comp(board, 1)), List.of()))
                .andExpect(status().isOk());
        String list = as(adminToken, get(PRODUCTS + "?size=50"), null).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString();
        Map<String, Boolean> flags = new HashMap<>();
        json.readTree(list).get("content").forEach(n -> flags.put(n.get("name").asString(), n.get("comboConfigured").asBoolean()));
        assertThat(flags).containsEntry("Combo parrilla", true).containsEntry("Combo pareja", true)
                .containsEntry("Tabla mixta", false).containsEntry("Cerveza", false);
        as(adminToken, put(PRODUCTS + "/" + combo), productBody("Combo parrilla", null, false, true))
                .andExpect(jsonPath("$.comboConfigured").value(true));

        as(adminToken, put(PRODUCTS + "/" + combo + "/combo"), body(List.of(), List.of())).andExpect(status().isOk());
        as(adminToken, put(PRODUCTS + "/" + combo), productBody("Combo parrilla", null, false, true))
                .andExpect(jsonPath("$.comboConfigured").value(false));
    }

    @Test
    @DisplayName("Regresión: las recetas planas siguen funcionando y un producto sin composición queda sin cambios")
    void flatRecipesUnaffected() throws Exception {
        as(adminToken, put(PRODUCTS + "/" + board + "/recipe"),
                Map.of("lines", List.of(Map.of("ingredientId", beer, "quantity", 2)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.lines.length()").value(1));
        as(adminToken, get(PRODUCTS + "/" + board + "/combo"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.components.length()").value(0));
        as(adminToken, put(PRODUCTS + "/" + board), productBody("Tabla mixta", null, false, true))
                .andExpect(jsonPath("$.comboConfigured").value(false));
        assertThat(count("SELECT count(*) FROM combo_component")).isZero();
    }

    // ---------- apoyo ----------

    private Map<String, Object> productBody(String name, String unit, boolean tracksStock, boolean sellable) {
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

    private static Map<String, Object> comp(long productId, int quantity) {
        return Map.of("productId", productId, "quantity", quantity);
    }

    private static Map<String, Object> opt(long productId, Boolean active) {
        Map<String, Object> m = new HashMap<>();
        m.put("productId", productId);
        if (active != null) {
            m.put("active", active);
        }
        return m;
    }

    @SafeVarargs
    private static Map<String, Object> group(String name, Map<String, Object>... options) {
        return Map.of("name", name, "options", new ArrayList<>(List.of(options)));
    }

    private static Map<String, Object> body(List<?> components, List<?> groups) {
        return Map.of("components", components, "groups", groups);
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

    private static String password(String username) {
        return username.equals("caja") ? "caja1234" : username + "123";
    }

    private String tokenOf(String username) throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", password(username)))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("token").asString();
    }
}
