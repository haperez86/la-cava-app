package co.lacava.gestion.menu.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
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

/**
 * Productos que no controlan existencias (combos). El menú es independiente de Inventario: se publican
 * sin lotes y Inventario (listado, resumen, CSV, entradas) solo ve los que sí controlan.
 */
class UntrackedProductIntegrationTest extends IntegrationTest {

    private static final String PRODUCTS = "/api/v1/products";
    private static final String NOT_TRACKED = "Este producto no controla existencias.";
    private static final Instant NOW = Instant.parse("2026-03-10T04:00:00Z");

    @Autowired
    private UserService users;

    @Autowired
    private InventoryService inventory;

    private final ObjectMapper json = new ObjectMapper();
    private String adminToken;
    private String waiterToken;
    private long adminId;

    @BeforeEach
    void setUp() throws Exception {
        adminId = users.create("admin", "Administrador", "admin123", Role.ADMIN).getId();
        users.create("laura", "Laura Gómez", "laura123", Role.WAITER);
        adminToken = tokenOf("admin");
        waiterToken = tokenOf("laura");
        clock.fixAt(NOW);
    }

    @Test
    @DisplayName("GET /products?state=ON_MENU incluye combos sin lote (orderable, available 0) y OUT_OF_STOCK no")
    void onMenuIncludesUntrackedWithoutLots() throws Exception {
        long combo = create(body("Combo copa + tabla", "Combos", false));
        create(body("Cerveza", "Bebidas", true));
        long wine = create(body("Vino", "Bebidas", true));
        inventory.loadSampleLot(wine, 5, LocalDate.of(2026, 4, 1), null, NOW, adminId);

        as(waiterToken, get(PRODUCTS).param("state", "ON_MENU"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].name").value(contains("Combo copa + tabla", "Vino")));
        as(waiterToken, get(PRODUCTS).param("state", "OUT_OF_STOCK"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].name").value(contains("Cerveza")));
        as(waiterToken, get(PRODUCTS).param("q", "Combo"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(combo))
                .andExpect(jsonPath("$.content[0].tracksStock").value(false))
                .andExpect(jsonPath("$.content[0].state").value("ON_MENU"))
                .andExpect(jsonPath("$.content[0].orderable").value(true))
                .andExpect(jsonPath("$.content[0].available").value(0));
    }

    @Test
    @DisplayName("GET /products?tracksStock filtra; ausente devuelve todos")
    void tracksStockFilter() throws Exception {
        create(body("Combo", "Combos", false));
        create(body("Cerveza", "Bebidas", true));

        as(waiterToken, get(PRODUCTS).param("tracksStock", "true"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].name").value(contains("Cerveza")));
        as(waiterToken, get(PRODUCTS).param("tracksStock", "false"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].name").value(contains("Combo")));
        as(waiterToken, get(PRODUCTS), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    @DisplayName("un producto nuevo sin tracksStock controla existencias; editar sin el campo lo conserva")
    void trackingDefaultsToTrueAndEditKeepsIt() throws Exception {
        long beer = create(body("Cerveza", "Bebidas", null));
        long combo = create(body("Combo", "Combos", false));

        as(waiterToken, get(PRODUCTS).param("q", "Cerveza"), null)
                .andExpect(jsonPath("$.content[0].tracksStock").value(true));
        as(adminToken, put(PRODUCTS + "/" + combo), body("Combo especial", "Combos", null))
                .andExpect(status().isOk()).andExpect(jsonPath("$.tracksStock").value(false));
        as(adminToken, put(PRODUCTS + "/" + beer), body("Cerveza", "Bebidas", false)).andExpect(status().isOk())
                .andExpect(jsonPath("$.tracksStock").value(false));
    }

    @Test
    @DisplayName("alta con initialLot y tracksStock=false: 400 con error de campo en español y no se crea nada")
    void initialLotOnUntrackedIsRejected() throws Exception {
        Map<String, Object> body = body("Combo", "Combos", false);
        body.put("initialLot", Map.of("quantity", 5, "expiresOn", "2099-12-31"));

        as(adminToken, post(PRODUCTS), body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("initialLot"))
                .andExpect(jsonPath("$.errors[0].message")
                        .value("Un producto que no controla existencias no admite lote inicial."));
        assertThat(count("SELECT count(*) FROM product")).isZero();
    }

    @Test
    @DisplayName("Inventario (listado, filtro, resumen) solo muestra los productos que controlan existencias")
    void inventoryOnlyShowsTracked() throws Exception {
        create(body("Combo", "Combos", false));
        create(body("Cerveza", "Bebidas", true));

        as(adminToken, get("/api/v1/inventory"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].name").value(contains("Cerveza")))
                .andExpect(jsonPath("$.totalElements").value(1));
        as(adminToken, get("/api/v1/inventory").param("includeInactive", "true"), null)
                .andExpect(jsonPath("$.content[*].name").value(not(hasItem("Combo"))));
        as(adminToken, get("/api/v1/inventory").param("state", "OUT"), null)
                .andExpect(jsonPath("$.content[*].name").value(contains("Cerveza")));
        // El resumen cuenta agotados solo entre los controlados: la cerveza sin lotes, no el combo.
        as(adminToken, get("/api/v1/inventory/summary"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.outOfStock").value(1));
    }

    @Test
    @DisplayName("el CSV de inventario no incluye productos sin control de existencias")
    void inventoryCsvExcludesUntracked() throws Exception {
        create(body("Combo", "Combos", false));
        create(body("Cerveza", "Bebidas", true));

        String csv = as(adminToken, get("/api/v1/reports/export/inventory.csv"), null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(csv).contains("Cerveza").doesNotContain("Combo");
    }

    @Test
    @DisplayName("el selector de Inventario (tracksStock=true) no lista combos")
    void inventorySelectorExcludesUntracked() throws Exception {
        create(body("Combo", "Combos", false));
        create(body("Cerveza", "Bebidas", true));

        as(adminToken, get(PRODUCTS).param("sellable", "true").param("tracksStock", "true").param("size", "100"), null)
                .andExpect(jsonPath("$.content[*].name").value(contains("Cerveza")));
    }

    @Test
    @DisplayName("entrada de lote y ajuste sobre un producto sin control de existencias: 422 \"Este producto no controla existencias.\"")
    void stockOperationsOnUntrackedAreRejected() throws Exception {
        long combo = create(body("Combo", "Combos", false));

        as(adminToken, post("/api/v1/inventory/lots"), Map.of("productId", combo, "quantity", 5, "expiresOn", "2099-12-31", "reason", "Compra"))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.detail").value(NOT_TRACKED));
        as(adminToken, post("/api/v1/inventory/adjustments"),
                Map.of("productId", combo, "countedStock", 5, "expiresOn", "2099-12-31", "reason", "Conteo"))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.detail").value(NOT_TRACKED));
        assertThat(count("SELECT count(*) FROM stock_lot")).isZero();
        assertThat(count("SELECT count(*) FROM stock_movement")).isZero();
    }

    // ---------- apoyo ----------

    private Map<String, Object> body(String name, String category, Boolean tracksStock) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("categoryId", categoryId(category));
        body.put("price", 15000);
        if (tracksStock != null) {
            body.put("tracksStock", tracksStock);
        }
        return body;
    }

    private long create(Map<String, Object> body) throws Exception {
        String response = as(adminToken, post(PRODUCTS), body).andExpect(status().isCreated()).andReturn()
                .getResponse().getContentAsString();
        return json.readTree(response).get("id").asLong();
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
