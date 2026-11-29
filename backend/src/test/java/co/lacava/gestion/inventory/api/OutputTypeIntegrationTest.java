package co.lacava.gestion.inventory.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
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

import co.lacava.gestion.inventory.application.InventoryService;
import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.ObjectMapper;

/** LCV-HU-25 (D53, D58): tipos de salida configurables, solo para el administrador. */
class OutputTypeIntegrationTest extends IntegrationTest {

    private static final String TYPES = "/api/v1/inventory/output-types";
    private static final String OUTPUTS = "/api/v1/inventory/outputs";
    private static final String DUPLICATE = "Ya existe un tipo de salida con ese nombre.";

    @Autowired
    private UserService users;

    @Autowired
    private InventoryService inventory;

    private final ObjectMapper json = new ObjectMapper();
    private final Map<Role, String> tokens = new HashMap<>();
    private long adminId;

    @BeforeEach
    void createUsers() throws Exception {
        adminId = users.create("admin", "Administrador", "admin123", Role.ADMIN).getId();
        users.create("camila", "Camila Torres", "camila123", Role.CASHIER);
        users.create("laura", "Laura Gómez", "laura123", Role.WAITER);
        users.create("jorge", "Jorge Ruiz", "jorge123", Role.KITCHEN);
        tokens.put(Role.ADMIN, tokenOf("admin", "admin123"));
        tokens.put(Role.CASHIER, tokenOf("camila", "camila123"));
        tokens.put(Role.WAITER, tokenOf("laura", "laura123"));
        tokens.put(Role.KITCHEN, tokenOf("jorge", "jorge123"));
    }

    @Test
    @DisplayName("CA1 el administrador crea (201, activo), edita, desactiva, reactiva y elimina un tipo de salida")
    void ca1AdminManagesTypes() throws Exception {
        long id = create("  Cortesía  ");
        assertThat(row(id)).containsEntry("name", "Cortesía").containsEntry("active", true);

        as(Role.ADMIN, put(TYPES + "/" + id), Map.of("name", "Degustación"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Degustación"))
                .andExpect(jsonPath("$.active").value(true));
        assertThat(row(id)).containsEntry("name", "Degustación");

        as(Role.ADMIN, patch(TYPES + "/" + id + "/active"), Map.of("active", false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
        assertThat(row(id)).containsEntry("active", false);
        as(Role.ADMIN, patch(TYPES + "/" + id + "/active"), Map.of("active", true))
                .andExpect(jsonPath("$.active").value(true));

        as(Role.ADMIN, delete(TYPES + "/" + id), null).andExpect(status().isNoContent());
        assertThat(count("SELECT count(*) FROM output_type WHERE id = " + id)).isZero();
    }

    @Test
    @DisplayName("CA1 nombre obligatorio, máximo 40, único sin mayúsculas (409) también al editar; inexistente: 404")
    void ca1Validation() throws Exception {
        for (Map<String, Object> body : List.<Map<String, Object>>of(Map.of("name", ""), Map.of("name", "   "),
                Map.of())) {
            as(Role.ADMIN, post(TYPES), body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[*].field").value(contains("name")));
        }
        as(Role.ADMIN, post(TYPES), Map.of("name", "x".repeat(41))).andExpect(status().isBadRequest());
        as(Role.ADMIN, post(TYPES), Map.of("name", "x".repeat(40))).andExpect(status().isCreated());

        long id = create("Cortesía");
        as(Role.ADMIN, post(TYPES), Map.of("name", "CORTESÍA")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(DUPLICATE));
        long other = create("Regalo");
        as(Role.ADMIN, put(TYPES + "/" + other), Map.of("name", " cortesía ")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(DUPLICATE));
        as(Role.ADMIN, put(TYPES + "/" + id), Map.of("name", "CORTESÍA")).andExpect(status().isOk());

        as(Role.ADMIN, put(TYPES + "/999"), Map.of("name", "Z")).andExpect(status().isNotFound());
        as(Role.ADMIN, patch(TYPES + "/999/active"), Map.of("active", true)).andExpect(status().isNotFound());
        as(Role.ADMIN, delete(TYPES + "/999"), null).andExpect(status().isNotFound());
        as(Role.ADMIN, patch(TYPES + "/" + id + "/active"), Map.of()).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("CA2 la lista de tipos activos (?active=true) omite los desactivados; sin filtro trae todos por nombre")
    void ca2ListsOnlyActiveTypes() throws Exception {
        long merma = create("Merma");
        long ajuste = create("Ajuste");
        as(Role.ADMIN, patch(TYPES + "/" + merma + "/active"), Map.of("active", false)).andExpect(status().isOk());

        as(Role.ADMIN, get(TYPES + "?active=true"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id").value(contains((int) ajuste)));
        as(Role.ADMIN, get(TYPES), null)
                .andExpect(jsonPath("$[*].name").value(contains("Ajuste", "Merma")))
                .andExpect(jsonPath("$[1].active").value(false));
    }

    @Test
    @DisplayName("CA2 un tipo usado en movimientos no se elimina (409) y sigue existiendo; solo se desactiva")
    void ca2UsedTypeCannotBeDeleted() throws Exception {
        long merma = create("Merma");
        long product = product();
        inventory.receiveLot(product, 5, LocalDate.now().plusDays(10), null, adminId);
        as(Role.ADMIN, post(OUTPUTS), Map.of("productId", product, "quantity", 1, "outputTypeId", merma,
                "note", "Rota")).andExpect(status().isOk());

        as(Role.ADMIN, delete(TYPES + "/" + merma), null).andExpect(status().isConflict());
        assertThat(count("SELECT count(*) FROM output_type WHERE id = " + merma)).isEqualTo(1);

        as(Role.ADMIN, patch(TYPES + "/" + merma + "/active"), Map.of("active", false))
                .andExpect(status().isOk());
        // Desactivado: ya no se puede elegir en una salida nueva (422) pero el histórico se conserva.
        as(Role.ADMIN, post(OUTPUTS), Map.of("productId", product, "quantity", 1, "outputTypeId", merma,
                "note", "Otra")).andExpect(status().isUnprocessableEntity());
        assertThat(count("SELECT count(*) FROM stock_movement WHERE output_type_id = " + merma)).isEqualTo(1);
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = { "CASHIER", "WAITER", "KITCHEN" })
    @DisplayName("CA1 los endpoints de tipos de salida dan 403 a cajero, mesero y preparación")
    void ca1ForbiddenForNonAdmin(Role role) throws Exception {
        long id = create("Merma");
        as(role, get(TYPES), null).andExpect(status().isForbidden());
        as(role, get(TYPES + "?active=true"), null).andExpect(status().isForbidden());
        as(role, post(TYPES), Map.of("name", "Nuevo")).andExpect(status().isForbidden());
        as(role, put(TYPES + "/" + id), Map.of("name", "Otro")).andExpect(status().isForbidden());
        as(role, patch(TYPES + "/" + id + "/active"), Map.of("active", false)).andExpect(status().isForbidden());
        as(role, delete(TYPES + "/" + id), null).andExpect(status().isForbidden());
        assertThat(row(id)).containsEntry("name", "Merma").containsEntry("active", true);
    }

    @Test
    @DisplayName("CA1 sin token los endpoints de tipos de salida dan 401")
    void ca1UnauthenticatedIs401() throws Exception {
        mockMvc.perform(get(TYPES)).andExpect(status().isUnauthorized());
        mockMvc.perform(post(TYPES).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"X\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete(TYPES + "/1")).andExpect(status().isUnauthorized());
    }

    // ---------- Apoyo ----------

    private long product() throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("name", "Copa de vino");
        body.put("categoryId", categoryId("Vinos"));
        body.put("price", 20000);
        String response = as(Role.ADMIN, post("/api/v1/products"), body).andExpect(status().isCreated()).andReturn()
                .getResponse().getContentAsString();
        return json.readTree(response).get("id").asLong();
    }

    private long create(String name) throws Exception {
        String response = as(Role.ADMIN, post(TYPES), Map.of("name", name)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("id").asLong();
    }

    private Map<String, Object> row(long id) {
        return jdbcTemplate.queryForMap("SELECT name, active FROM output_type WHERE id = ?", id);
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
