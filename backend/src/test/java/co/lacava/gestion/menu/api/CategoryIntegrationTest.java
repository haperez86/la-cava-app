package co.lacava.gestion.menu.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.ObjectMapper;

/** LCV-HU-22 (D57): CRUD de categorías solo para el administrador. */
class CategoryIntegrationTest extends IntegrationTest {

    private static final String CATEGORIES = "/api/v1/categories";
    private static final String PRODUCTS = "/api/v1/products";
    private static final String DUPLICATE = "Ya existe una categoría con ese nombre.";

    @Autowired
    private UserService users;

    private final ObjectMapper json = new ObjectMapper();
    private final Map<Role, String> tokens = new HashMap<>();

    @BeforeEach
    void createUsers() throws Exception {
        users.create("admin", "Administrador", "admin123", Role.ADMIN);
        users.create("camila", "Camila Torres", "camila123", Role.CASHIER);
        users.create("laura", "Laura Gómez", "laura123", Role.WAITER);
        users.create("jorge", "Jorge Ruiz", "jorge123", Role.KITCHEN);
        tokens.put(Role.ADMIN, tokenOf("admin", "admin123"));
        tokens.put(Role.CASHIER, tokenOf("camila", "camila123"));
        tokens.put(Role.WAITER, tokenOf("laura", "laura123"));
        tokens.put(Role.KITCHEN, tokenOf("jorge", "jorge123"));
    }

    @Test
    @DisplayName("CA1 el administrador crea una categoría (201), la renombra y la elimina (204)")
    void ca1AdminCreatesRenamesAndDeletes() throws Exception {
        long id = create("  Vinos  ");

        as(Role.ADMIN, get(CATEGORIES), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].name").value("Vinos"))
                .andExpect(jsonPath("$[0].active").value(true));

        as(Role.ADMIN, put(CATEGORIES + "/" + id), Map.of("name", "Vinos y licores"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.name").value("Vinos y licores"))
                .andExpect(jsonPath("$.active").value(true));
        assertThat(name(id)).isEqualTo("Vinos y licores");

        as(Role.ADMIN, delete(CATEGORIES + "/" + id), null).andExpect(status().isNoContent());
        assertThat(count("SELECT count(*) FROM category")).isZero();
    }

    @Test
    @DisplayName("T4 categorías conservan descripción y estado; las inactivas no se asignan y se filtran opcionalmente")
    void categoryDescriptionActiveAndAssignmentRules() throws Exception {
        String created = as(Role.ADMIN, post(CATEGORIES), Map.of("name", "Vinos", "description", "Bebidas de uva"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.description").value("Bebidas de uva"))
                .andExpect(jsonPath("$.active").value(true))
                .andReturn().getResponse().getContentAsString();
        long id = json.readTree(created).get("id").asLong();
        Map<String, Object> product = new HashMap<>();
        product.put("name", "Copa de vino tinto");
        product.put("categoryId", id);
        product.put("price", 18000);
        as(Role.ADMIN, post(PRODUCTS), product).andExpect(status().isCreated());
        long bodega = create("Bodega");
        Map<String, Object> secondProduct = new HashMap<>(product);
        secondProduct.put("name", "Botella de vino");
        secondProduct.put("categoryId", bodega);
        String secondProductJson = as(Role.ADMIN, post(PRODUCTS), secondProduct).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long secondProductId = json.readTree(secondProductJson).get("id").asLong();

        as(Role.ADMIN, put(CATEGORIES + "/" + id), Map.of("name", "Vinos", "description", "Selección de vinos",
                "active", false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value("Selección de vinos"))
                .andExpect(jsonPath("$.active").value(false));
        as(Role.ADMIN, put(CATEGORIES + "/" + id), Map.of("name", "Vinos"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value("Selección de vinos"))
                .andExpect(jsonPath("$.active").value(false));
        as(Role.ADMIN, get(CATEGORIES), null).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Bodega"))
                .andExpect(jsonPath("$[1].active").value(false));
        as(Role.ADMIN, get(CATEGORIES).param("active", "true"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name").value(hasItem("Bodega")))
                .andExpect(jsonPath("$[*].name").value(not(hasItem("Vinos"))));

        product.put("name", "Nueva botella de vino");
        as(Role.ADMIN, post(PRODUCTS), product).andExpect(status().isUnprocessableEntity());
        secondProduct.put("categoryId", id);
        as(Role.ADMIN, put(PRODUCTS + "/" + secondProductId), secondProduct)
                .andExpect(status().isUnprocessableEntity());
        assertThat(jdbcTemplate.queryForObject("SELECT category_id FROM product WHERE id = ?", Long.class,
                secondProductId)).isEqualTo(bodega);
        assertThat(count("SELECT count(*) FROM product")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM category WHERE active = false")).isEqualTo(1);
    }

    @Test
    @DisplayName("T4 crear categoría puede marcarla inactiva y una descripción demasiado larga no crea nada")
    void createInactiveCategoryAndValidateDescription() throws Exception {
        as(Role.ADMIN, post(CATEGORIES), Map.of("name", "Retirada", "description", "Antigua", "active", false))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.description").value("Antigua"));
        as(Role.ADMIN, get(CATEGORIES).param("active", "true"), null)
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        as(Role.ADMIN, post(CATEGORIES), Map.of("name", "Inválida", "description", "x".repeat(121)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'description')].message")
                        .value(hasItem("La descripción admite máximo 120 caracteres.")));
        assertThat(count("SELECT count(*) FROM category")).isEqualTo(1);
    }

    @Test
    @DisplayName("CA1 el nombre es obligatorio (vacío, en blanco o ausente) y admite máximo 40 caracteres: 400")
    void ca1NameRequiredAndMaxLength() throws Exception {
        for (Map<String, Object> body : java.util.List.<Map<String, Object>>of(Map.of("name", ""),
                Map.of("name", "   "), Map.of())) {
            as(Role.ADMIN, post(CATEGORIES), body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value("Revisa los datos enviados."))
                    .andExpect(jsonPath("$.errors[?(@.field == 'name')].message")
                            .value(hasItem("El nombre es obligatorio.")));
        }
        as(Role.ADMIN, post(CATEGORIES), Map.of("name", "x".repeat(41)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'name')].message")
                        .value(hasItem("El nombre admite máximo 40 caracteres.")));
        as(Role.ADMIN, post(CATEGORIES), Map.of("name", "x".repeat(40))).andExpect(status().isCreated());
        assertThat(count("SELECT count(*) FROM category")).isEqualTo(1);

        long id = create("Tablas");
        as(Role.ADMIN, put(CATEGORIES + "/" + id), Map.of("name", " "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == 'name')].message")
                        .value(hasItem("El nombre es obligatorio.")));
        assertThat(name(id)).isEqualTo("Tablas");
    }

    @Test
    @DisplayName("CA1 el nombre es único sin distinguir mayúsculas ni espacios: crear y renombrar duplicado da 409")
    void ca1NameIsUniqueCaseInsensitive() throws Exception {
        create("Vinos");
        long tablas = create("Tablas");

        as(Role.ADMIN, post(CATEGORIES), Map.of("name", "  vINOS "))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(DUPLICATE));
        as(Role.ADMIN, put(CATEGORIES + "/" + tablas), Map.of("name", "VINOS"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(DUPLICATE));
        assertThat(count("SELECT count(*) FROM category")).isEqualTo(2);
        assertThat(name(tablas)).isEqualTo("Tablas");

        // Conservar el propio nombre (cambiando solo mayúsculas) no es un duplicado.
        as(Role.ADMIN, put(CATEGORIES + "/" + tablas), Map.of("name", "TABLAS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("TABLAS"));
    }

    @Test
    @DisplayName("CA2 no se puede eliminar una categoría con productos asociados: 409 con mensaje claro y no se borra")
    void ca2CannotDeleteCategoryWithProducts() throws Exception {
        long id = create("Vinos");
        Map<String, Object> product = new HashMap<>();
        product.put("name", "Copa de vino tinto");
        product.put("categoryId", id);
        product.put("price", 18000);
        as(Role.ADMIN, post(PRODUCTS), product).andExpect(status().isCreated());

        as(Role.ADMIN, delete(CATEGORIES + "/" + id), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("No se puede eliminar la categoría porque tiene productos "
                        + "asociados. Cambia la categoría de esos productos y vuelve a intentarlo."));
        assertThat(count("SELECT count(*) FROM category")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM product")).isEqualTo(1);
    }

    @Test
    @DisplayName("CA2 una categoría que quedó sin productos (los productos se pasaron a otra) sí se elimina")
    void ca2CanDeleteOnceProductsMoved() throws Exception {
        long vinos = create("Vinos");
        long bodega = create("Bodega");
        Map<String, Object> product = new HashMap<>();
        product.put("name", "Copa de vino tinto");
        product.put("categoryId", vinos);
        product.put("price", 18000);
        String response = as(Role.ADMIN, post(PRODUCTS), product).andExpect(status().isCreated()).andReturn()
                .getResponse().getContentAsString();
        long productId = json.readTree(response).get("id").asLong();
        product.put("categoryId", bodega);
        as(Role.ADMIN, put(PRODUCTS + "/" + productId), product).andExpect(status().isOk());

        as(Role.ADMIN, delete(CATEGORIES + "/" + vinos), null).andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("T5 renombrar una categoría hace que sus productos expongan el nombre nuevo")
    void t5RenamedCategoryShowsInProducts() throws Exception {
        long id = create("Vinos");
        Map<String, Object> product = new HashMap<>();
        product.put("name", "Copa de vino tinto");
        product.put("categoryId", id);
        product.put("price", 18000);
        String response = as(Role.ADMIN, post(PRODUCTS), product).andExpect(status().isCreated()).andReturn()
                .getResponse().getContentAsString();
        long productId = json.readTree(response).get("id").asLong();

        as(Role.ADMIN, put(CATEGORIES + "/" + id), Map.of("name", "Vinos y licores")).andExpect(status().isOk());

        as(Role.ADMIN, get(PRODUCTS), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].categoryId").value(id))
                .andExpect(jsonPath("$.content[0].categoryName").value("Vinos y licores"));
        assertThat(productId).isPositive();
    }

    @Test
    @DisplayName("T5 un producto ya asociado a una categoría que se inactiva la conserva al editarlo; moverlo a otra inactiva da 422")
    void t5InactiveCategoryKeepsExistingProducts() throws Exception {
        long vinos = create("Vinos");
        long bodega = create("Bodega");
        Map<String, Object> product = new HashMap<>();
        product.put("name", "Copa de vino tinto");
        product.put("categoryId", vinos);
        product.put("price", 18000);
        String response = as(Role.ADMIN, post(PRODUCTS), product).andExpect(status().isCreated()).andReturn()
                .getResponse().getContentAsString();
        long productId = json.readTree(response).get("id").asLong();

        as(Role.ADMIN, put(CATEGORIES + "/" + vinos), Map.of("name", "Vinos", "active", false))
                .andExpect(status().isOk());

        // El producto ya asociado sigue visible y se puede editar sin cambiar su categoría inactiva.
        as(Role.ADMIN, get(PRODUCTS), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].categoryName").value("Vinos"));
        product.put("price", 19000);
        as(Role.ADMIN, put(PRODUCTS + "/" + productId), product).andExpect(status().isOk());
        assertThat(jdbcTemplate.queryForObject("SELECT category_id FROM product WHERE id = ?", Long.class,
                productId)).isEqualTo(vinos);

        // Salir a una categoría activa funciona, pero volver a la inactiva ya es una asignación nueva.
        product.put("categoryId", bodega);
        as(Role.ADMIN, put(PRODUCTS + "/" + productId), product).andExpect(status().isOk());
        product.put("categoryId", vinos);
        as(Role.ADMIN, put(PRODUCTS + "/" + productId), product).andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("CA1 renombrar o eliminar una categoría inexistente da 404")
    void ca1UnknownCategoryIs404() throws Exception {
        as(Role.ADMIN, put(CATEGORIES + "/999"), Map.of("name", "Vinos"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("La categoría no existe."));
        as(Role.ADMIN, delete(CATEGORIES + "/999"), null)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("La categoría no existe."));
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = { "CASHIER", "WAITER", "KITCHEN" })
    @DisplayName("CA1 crear, renombrar y eliminar categorías es solo del administrador: 403 para los demás roles")
    void ca1OnlyAdminWrites(Role role) throws Exception {
        long id = create("Vinos");

        as(role, post(CATEGORIES), Map.of("name", "Tablas")).andExpect(status().isForbidden());
        as(role, put(CATEGORIES + "/" + id), Map.of("name", "Otra")).andExpect(status().isForbidden());
        as(role, delete(CATEGORIES + "/" + id), null).andExpect(status().isForbidden());
        // Leer la lista sigue permitido a todos los roles (para el selector del producto y los filtros).
        as(role, get(CATEGORIES), null).andExpect(status().isOk());

        assertThat(count("SELECT count(*) FROM category")).isEqualTo(1);
        assertThat(name(id)).isEqualTo("Vinos");
    }

    @Test
    @DisplayName("CA1 sin token las operaciones de categorías dan 401")
    void ca1RequiresAuthentication() throws Exception {
        mockMvc.perform(post(CATEGORIES).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"X\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete(CATEGORIES + "/1")).andExpect(status().isUnauthorized());
    }

    // ---------- utilidades ----------

    private long create(String name) throws Exception {
        String response = as(Role.ADMIN, post(CATEGORIES), Map.of("name", name)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("id").asLong();
    }

    private String name(long id) {
        return jdbcTemplate.queryForObject("SELECT name FROM category WHERE id = ?", String.class, id);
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

    private String tokenOf(String username, String password) throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("username", username, "password", password))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("token").asString();
    }
}
