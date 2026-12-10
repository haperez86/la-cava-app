package co.lacava.gestion.menu.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.hibernate.SessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import jakarta.persistence.EntityManagerFactory;
import tools.jackson.databind.ObjectMapper;

/**
 * P7 endurecimiento de la Ola 1: escrituras de composición sin carreras (bloqueo ordenado de filas de producto),
 * componentes que dejan de ser válidos (sellable), consultas acotadas de {@code comboConfigured} y 404.
 */
@TestPropertySource(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class ComboHardeningIntegrationTest extends IntegrationTest {

    private static final String PRODUCTS = "/api/v1/products";
    private static final int ROUNDS = 8;

    @Autowired
    private UserService users;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private final ObjectMapper json = new ObjectMapper();
    private String token;
    private long comboA;
    private long comboB;
    private long member;
    private long ingredient;

    @BeforeEach
    void setUp() throws Exception {
        users.create("admin", "Administrador", "admin123", Role.ADMIN);
        token = tokenOf("admin");
        comboA = create("Combo A", null, false, true);
        comboB = create("Combo B", null, false, true);
        member = create("Cerveza", "unidad", true, true);
        ingredient = create("Queso", "g", true, false);
    }

    @Test
    @DisplayName("Carrera: dos PUT cruzados que formarían un combo anidado nunca tienen éxito los dos (uno 200 y otro 422)")
    void crossedPutsNeverNest() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            List<MockHttpServletResponse> replies = race(
                    () -> call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of(comp(comboB, 1)))),
                    () -> call(put(PRODUCTS + "/" + comboB + "/combo"), body(List.of(comp(comboA, 1)))));
            assertThat(replies.stream().map(MockHttpServletResponse::getStatus).sorted().toList())
                    .as("ronda %d", round).containsExactly(200, 422);
            assertThat(count("SELECT count(*) FROM combo_component")).isEqualTo(1);
            call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of()));
            call(put(PRODUCTS + "/" + comboB + "/combo"), body(List.of()));
            assertThat(count("SELECT count(*) FROM combo_component")).isZero();
        }
    }

    @Test
    @DisplayName("Carrera: PUT de composición contra PUT de receta del mismo producto nunca deja combo con receta (uno 200 y otro 422)")
    void comboPutVsRecipePut() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            List<MockHttpServletResponse> replies = race(
                    () -> call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of(comp(member, 1)))),
                    () -> call(put(PRODUCTS + "/" + comboA + "/recipe"),
                            Map.of("lines", List.of(Map.of("ingredientId", ingredient, "quantity", 1)))));
            assertThat(replies.stream().map(MockHttpServletResponse::getStatus).sorted().toList())
                    .as("ronda %d", round).containsExactly(200, 422);
            long withComposition = count("SELECT count(*) FROM combo_component WHERE combo_id = " + comboA);
            long withRecipe = count("SELECT count(*) FROM recipe_line WHERE product_id = " + comboA);
            assertThat(withComposition + withRecipe).as("composición + receta").isEqualTo(1);
            call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of()));
            call(put(PRODUCTS + "/" + comboA + "/recipe"), Map.of("lines", List.of()));
        }
    }

    @Test
    @DisplayName("Carrera: PUT de composición contra editar el producto con control de existencias nunca deja un combo que controla stock")
    void comboPutVsTracksStockUpdate() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            Map<String, Object> tracked = productBody("Combo A", null, true, true);
            List<MockHttpServletResponse> replies = race(
                    () -> call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of(comp(member, 1)))),
                    () -> call(put(PRODUCTS + "/" + comboA), tracked));
            assertThat(replies.stream().map(MockHttpServletResponse::getStatus).sorted().toList())
                    .as("ronda %d", round).containsExactly(200, 422);
            assertThat(count("SELECT count(*) FROM product p WHERE p.id = " + comboA + " AND p.tracks_stock AND "
                    + "EXISTS (SELECT 1 FROM combo_component c WHERE c.combo_id = p.id)")).isZero();
            call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of()));
            call(put(PRODUCTS + "/" + comboA), productBody("Combo A", null, false, true));
        }
    }

    @Test
    @DisplayName("Poner sellable=false a un componente u opción de un combo, o a un combo con composición, es 422")
    void cannotStopSellingMembersOrConfiguredCombos() throws Exception {
        call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of(comp(member, 1))));

        as(put(PRODUCTS + "/" + member), productBody("Cerveza", "unidad", true, false))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Este producto es componente u opción de un combo: "
                        + "quítalo de esos combos antes de dejar de venderlo."));
        as(put(PRODUCTS + "/" + comboA), productBody("Combo A", null, false, false))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Un combo con componentes u opciones debe seguir siendo "
                        + "vendible: quita primero la composición."));
        assertThat(count("SELECT count(*) FROM product WHERE id IN (" + member + ", " + comboA + ") AND sellable"))
                .isEqualTo(2);

        // un producto fuera de combos sí puede dejar de venderse, y tras quitar la composición también el combo
        as(put(PRODUCTS + "/" + comboB), productBody("Combo B", null, false, false)).andExpect(status().isOk());
        call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of()));
        as(put(PRODUCTS + "/" + member), productBody("Cerveza", "unidad", true, false)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Retirar de la carta (setActive false) un componente sigue permitido y la composición se conserva")
    void deactivatingAComponentIsAllowed() throws Exception {
        call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of(comp(member, 1))));
        as(patch(PRODUCTS + "/" + member + "/active"), Map.of("active", false)).andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
        as(get(PRODUCTS + "/" + comboA + "/combo"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.components[0].productId").value(member));
    }

    @Test
    @DisplayName("comboConfigured en la lista no genera consultas por producto: mismas sentencias con 2 y con 40 productos")
    void comboConfiguredHasBoundedQueries() throws Exception {
        call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of(comp(member, 1))));
        long small = statementsOfList();
        for (int i = 0; i < 38; i++) {
            create("Producto " + i, null, false, true);
        }
        long large = statementsOfList();
        assertThat(count("SELECT count(*) FROM product")).isGreaterThan(40);
        assertThat(large).isEqualTo(small);
    }

    @Test
    @DisplayName("PUT de combo sobre un producto inexistente → 404, con composición y con composición vacía")
    void putOnMissingProductIs404() throws Exception {
        as(put(PRODUCTS + "/999999/combo"), body(List.of())).andExpect(status().isNotFound());
        as(put(PRODUCTS + "/999999/combo"), body(List.of(comp(member, 1)))).andExpect(status().isNotFound());
    }

    // ---------- apoyo ----------

    private long statementsOfList() throws Exception {
        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        as(get(PRODUCTS + "?size=50"), null).andExpect(status().isOk());
        return statistics.getPrepareStatementCount();
    }

    private static Map<String, Object> body(List<?> components) {
        return Map.of("components", components, "groups", List.of());
    }

    private static Map<String, Object> comp(long productId, int quantity) {
        return Map.of("productId", productId, "quantity", quantity);
    }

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
        String response = as(post(PRODUCTS), productBody(name, unit, tracksStock, sellable))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("id").asLong();
    }

    private long count(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    private ResultActions as(MockHttpServletRequestBuilder request, Object body) throws Exception {
        request.header("Authorization", "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mockMvc.perform(request);
    }

    private MockHttpServletResponse call(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return as(request, body).andReturn().getResponse();
    }

    @SafeVarargs
    private List<MockHttpServletResponse> race(Callable<MockHttpServletResponse>... tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.length);
        try {
            CountDownLatch ready = new CountDownLatch(tasks.length);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
            for (Callable<MockHttpServletResponse> task : tasks) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return task.call();
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            List<MockHttpServletResponse> replies = new ArrayList<>();
            for (Future<MockHttpServletResponse> future : futures) {
                replies.add(future.get(30, TimeUnit.SECONDS));
            }
            return replies;
        } finally {
            pool.shutdownNow();
        }
    }

    private String tokenOf(String username) throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", username + "123"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("token").asString();
    }
}
