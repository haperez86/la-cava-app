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
    @DisplayName("isCombo: true solo para la categoría Combos (sin mayúsculas ni acentos), en listado y detalle")
    void isComboFollowsCategory() throws Exception {
        long inCombos = createIn("Combo vacío", "Combos");
        long inComboLower = createIn("Combo singular", "COMBO");
        // no hay GET de detalle: la respuesta de PUT (edición) devuelve el mismo producto
        as(put(PRODUCTS + "/" + inCombos), productBodyIn("Combo vacío", "Combos"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.isCombo").value(true));
        as(put(PRODUCTS + "/" + inComboLower), productBodyIn("Combo singular", "COMBO"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.isCombo").value(true));
        as(put(PRODUCTS + "/" + member), productBody("Cerveza", "unidad", true, true))
                .andExpect(status().isOk()).andExpect(jsonPath("$.isCombo").value(false));
        as(get(PRODUCTS + "?size=50"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[?(@.id==" + inCombos + ")].isCombo").value(true))
                .andExpect(jsonPath("$.content[?(@.id==" + member + ")].isCombo").value(false));
    }

    @Test
    @DisplayName("Un producto de categoría Combos sin composición no puede ser componente ni opción (422); uno de otra categoría sí")
    void comboCategoryMemberIsRejectedEvenWithoutComposition() throws Exception {
        long emptyCombo = createIn("Combo sin armar", "Combos");
        String message = "«Combo sin armar» es un combo: no se admiten combos dentro de combos.";
        as(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of(comp(emptyCombo, 1))))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.detail").value(message));
        as(put(PRODUCTS + "/" + comboA + "/combo"), Map.of("components", List.of(), "groups", List.of(
                Map.of("name", "Elige", "options", List.of(Map.of("productId", emptyCombo))))))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.detail").value(message));
        as(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of(comp(member, 1)))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("isCombo no genera consultas por producto: mismas sentencias con 2 y con 40 productos")
    void isComboHasBoundedQueries() throws Exception {
        createIn("Combo vacío", "Combos");
        long small = statementsOfList();
        for (int i = 0; i < 38; i++) {
            createIn("Otro " + i, i % 2 == 0 ? "Combos" : "Carta");
        }
        assertThat(statementsOfList()).isEqualTo(small);
    }

    private static final String MEMBER_TO_COMBOS = "Este producto es componente u opción de un combo: no puede pasar "
            + "a la categoría de combos mientras tenga ese uso.";

    private Map<String, Object> memberBodyIn(String name, String category) {
        Map<String, Object> body = productBody(name, "unidad", true, true);
        body.put("categoryId", categoryId(category));
        return body;
    }

    private Map<String, Object> optionGroup(long productId) {
        return Map.of("name", "Elige", "options", List.of(Map.of("productId", productId)));
    }

    @Test
    @DisplayName("S2.1 Un componente fijo de un combo no puede pasar a la categoría Combos (422); queda intacto")
    void fixedComponentCannotMoveToCombos() throws Exception {
        call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of(comp(member, 2))));
        as(put(PRODUCTS + "/" + member), memberBodyIn("Cerveza", "Combos"))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.detail").value(MEMBER_TO_COMBOS));
        assertThat(count("SELECT count(*) FROM product WHERE id = " + member + " AND category_id = "
                + categoryId("Carta"))).isEqualTo(1);
        as(get(PRODUCTS + "/" + comboA + "/combo"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.components[0].productId").value(member))
                .andExpect(jsonPath("$.components[0].quantity").value(2));
    }

    @Test
    @DisplayName("S2.2 Una opción de un grupo no puede pasar a la categoría Combo (422)")
    void groupOptionCannotMoveToCombos() throws Exception {
        as(put(PRODUCTS + "/" + comboA + "/combo"), Map.of("components", List.of(), "groups",
                List.of(optionGroup(member)))).andExpect(status().isOk());
        as(put(PRODUCTS + "/" + member), memberBodyIn("Cerveza", "Combo"))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.detail").value(MEMBER_TO_COMBOS));
        as(get(PRODUCTS + "/" + comboA + "/combo"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[0].options[0].productId").value(member));
    }

    @Test
    @DisplayName("S2.3 Un miembro de varios combos no puede pasar a Combos (422); las dos composiciones se conservan")
    void memberOfSeveralCombosCannotMoveToCombos() throws Exception {
        call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of(comp(member, 1))));
        as(put(PRODUCTS + "/" + comboB + "/combo"), Map.of("components", List.of(), "groups",
                List.of(optionGroup(member)))).andExpect(status().isOk());
        as(put(PRODUCTS + "/" + member), memberBodyIn("Cerveza", "Combos"))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.detail").value(MEMBER_TO_COMBOS));
        as(get(PRODUCTS + "/" + comboA + "/combo"), null).andExpect(jsonPath("$.components[0].productId").value(member));
        as(get(PRODUCTS + "/" + comboB + "/combo"), null)
                .andExpect(jsonPath("$.groups[0].options[0].productId").value(member));
    }

    @Test
    @DisplayName("S2.4 Un miembro de combo sí puede cambiar a otra categoría que no es Combos (200)")
    void memberCanMoveToNonComboCategory() throws Exception {
        call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of(comp(member, 1))));
        as(put(PRODUCTS + "/" + member), memberBodyIn("Cerveza", "Bebidas")).andExpect(status().isOk())
                .andExpect(jsonPath("$.isCombo").value(false));
        as(get(PRODUCTS + "/" + comboA + "/combo"), null).andExpect(jsonPath("$.components[0].productId").value(member));
    }

    @Test
    @DisplayName("S2.5 Un producto sin combos puede cambiar de categoría, incluida Combos (200)")
    void nonMemberCanMoveToCombos() throws Exception {
        as(put(PRODUCTS + "/" + member), memberBodyIn("Cerveza", "Combos")).andExpect(status().isOk())
                .andExpect(jsonPath("$.isCombo").value(true));
    }

    @Test
    @DisplayName("S1 Un miembro que ya está en Combos (dato histórico) puede editar otros campos sin cambiar de categoría")
    void legacyMemberInCombosCanBeEditedWithoutCategoryChange() throws Exception {
        call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of(comp(member, 1))));
        jdbcTemplate.update("UPDATE product SET category_id = ? WHERE id = ?", categoryId("Combos"), member);
        as(put(PRODUCTS + "/" + member), memberBodyIn("Cerveza fría", "Combos")).andExpect(status().isOk());
    }

    private static final String CATEGORIES = "/api/v1/categories";

    private long newCategory(String name) throws Exception {
        String response = as(post(CATEGORIES), Map.of("name", name)).andExpect(status().isCreated()).andReturn()
                .getResponse().getContentAsString();
        return json.readTree(response).get("id").asLong();
    }

    private long productInCategory(String name, long categoryId) throws Exception {
        Map<String, Object> body = productBody(name, "unidad", true, true);
        body.put("categoryId", categoryId);
        String response = as(post(PRODUCTS), body).andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString();
        return json.readTree(response).get("id").asLong();
    }

    private String categoryName(long id) {
        return jdbcTemplate.queryForObject("SELECT name FROM category WHERE id = ?", String.class, id);
    }

    private void assertCategoryRenameRejected(long categoryId, String newName, String original, String... names)
            throws Exception {
        String response = as(put(CATEGORIES + "/" + categoryId), Map.of("name", newName))
                .andExpect(status().isUnprocessableContent()).andReturn().getResponse().getContentAsString();
        String detail = json.readTree(response).get("detail").asString();
        assertThat(detail).startsWith("No se puede renombrar la categoría a «Combos»: contiene productos que son "
                + "componentes u opciones de un combo (");
        for (String name : names) {
            assertThat(detail).contains(name);
        }
        assertThat(categoryName(categoryId)).isEqualTo(original);
    }

    @Test
    @DisplayName("Cat-S2.1 Renombrar a Combos una categoría con un componente fijo → 422; el nombre no cambia")
    void categoryWithFixedComponentCannotBecomeCombos() throws Exception {
        long vinos = newCategory("Vinos");
        long vino = productInCategory("Vino tinto", vinos);
        call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of(comp(vino, 2))));
        assertCategoryRenameRejected(vinos, "Combos", "Vinos", "Vino tinto");
        as(get(PRODUCTS + "/" + comboA + "/combo"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.components[0].productId").value(vino))
                .andExpect(jsonPath("$.components[0].quantity").value(2));
    }

    @Test
    @DisplayName("Cat-S2.2 Renombrar a «CÓMBO» (singular, acentos y mayúsculas) una categoría con una opción de grupo → 422")
    void categoryWithGroupOptionCannotBecomeCombo() throws Exception {
        long vinos = newCategory("Vinos");
        long vino = productInCategory("Vino tinto", vinos);
        as(put(PRODUCTS + "/" + comboA + "/combo"), Map.of("components", List.of(), "groups",
                List.of(optionGroup(vino)))).andExpect(status().isOk());
        assertCategoryRenameRejected(vinos, "  CÓMBO ", "Vinos", "Vino tinto");
        as(get(PRODUCTS + "/" + comboA + "/combo"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[0].options[0].productId").value(vino));
    }

    @Test
    @DisplayName("Cat-S2.3 Productos de la categoría asociados a varios combos → 422 y ambas composiciones intactas")
    void categoryWithMembersOfSeveralCombosCannotBecomeCombos() throws Exception {
        long vinos = newCategory("Vinos");
        long tinto = productInCategory("Vino tinto", vinos);
        long blanco = productInCategory("Vino blanco", vinos);
        call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of(comp(tinto, 1))));
        as(put(PRODUCTS + "/" + comboB + "/combo"), Map.of("components", List.of(), "groups",
                List.of(optionGroup(blanco)))).andExpect(status().isOk());
        assertCategoryRenameRejected(vinos, "Combos", "Vinos", "Vino tinto", "Vino blanco");
        as(get(PRODUCTS + "/" + comboA + "/combo"), null).andExpect(jsonPath("$.components[0].productId").value(tinto));
        as(get(PRODUCTS + "/" + comboB + "/combo"), null)
                .andExpect(jsonPath("$.groups[0].options[0].productId").value(blanco));
    }

    @Test
    @DisplayName("Cat-S2.4 Una categoría sin productos de combos se puede renombrar a Combos (200)")
    void categoryWithoutMembersCanBecomeCombos() throws Exception {
        long vinos = newCategory("Vinos");
        productInCategory("Vino tinto", vinos);
        as(put(CATEGORIES + "/" + vinos), Map.of("name", "Combos")).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Combos"));
        assertThat(categoryName(vinos)).isEqualTo("Combos");
    }

    @Test
    @DisplayName("Cat-S2.5 Una categoría con miembros se puede renombrar a un nombre que no es de combo (200)")
    void categoryWithMembersCanBeRenamedToNonCombo() throws Exception {
        long vinos = newCategory("Vinos");
        long vino = productInCategory("Vino tinto", vinos);
        call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of(comp(vino, 1))));
        as(put(CATEGORIES + "/" + vinos), Map.of("name", "Vinos y licores")).andExpect(status().isOk());
        assertThat(categoryName(vinos)).isEqualTo("Vinos y licores");
    }

    @Test
    @DisplayName("Cat-S2.6 Con descripción/activo el nombre nuevo de combo se bloquea; si ya se llamaba Combos, no")
    void updatePathChecksOnlyWhenNameBecomesCombo() throws Exception {
        long vinos = newCategory("Vinos");
        long vino = productInCategory("Vino tinto", vinos);
        call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of(comp(vino, 1))));
        as(put(CATEGORIES + "/" + vinos), Map.of("name", "Combos", "description", "x", "active", false))
                .andExpect(status().isUnprocessableContent());
        assertThat(categoryName(vinos)).isEqualTo("Vinos");
        // Dato histórico: ya se llama Combos (mismo nombre normalizado) → solo cambia descripción/activo.
        jdbcTemplate.update("UPDATE category SET name = 'Combos' WHERE id = ?", vinos);
        as(put(CATEGORIES + "/" + vinos), Map.of("name", "combos", "description", "Nueva", "active", false))
                .andExpect(status().isOk());
        as(put(CATEGORIES + "/" + vinos), Map.of("name", "Combos", "description", "Otra"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Cat-S3 Carrera: renombrar la categoría a Combos contra agregar uno de sus productos a un combo nunca tienen éxito los dos")
    void categoryRenameVsComboReplaceNeverBothSucceed() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            long cat = newCategory("Vinos " + round);
            long vino = productInCategory("Vino " + round, cat);
            List<MockHttpServletResponse> replies = race(
                    () -> call(put(CATEGORIES + "/" + cat), Map.of("name", "Combos")),
                    () -> call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of(comp(vino, 1)))));
            assertThat(replies.stream().map(MockHttpServletResponse::getStatus).sorted().toList())
                    .as("ronda %d", round).containsExactly(200, 422);
            long inComboCategory = count("SELECT count(*) FROM combo_component cc JOIN product p ON p.id = "
                    + "cc.component_id JOIN category c ON c.id = p.category_id WHERE lower(c.name) = 'combos'");
            assertThat(inComboCategory).as("ronda %d: ningún miembro en Combos", round).isZero();
            call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of()));
            jdbcTemplate.update("UPDATE category SET name = ? WHERE id = ?", "Vinos " + round, cat);
        }
    }

    @Test
    @DisplayName("Cat-S4 Carrera: mover un miembro de combo a la categoría C contra renombrar C a Combos: gana uno solo, sin interbloqueo")
    void memberMoveVsCategoryRenameNeverBothSucceed() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            long cat = newCategory("Vinos S4 " + round);
            long miembro = productInCategory("Miembro S4 " + round, newCategory("Origen S4 " + round));
            as(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of(comp(miembro, 1)))).andExpect(status().isOk());
            Map<String, Object> move = productBody("Miembro S4 " + round, "unidad", true, true);
            move.put("categoryId", cat);
            List<MockHttpServletResponse> replies = race(
                    () -> call(put(PRODUCTS + "/" + miembro), move),
                    () -> call(put(CATEGORIES + "/" + cat), Map.of("name", "Combos")));
            int moveStatus = replies.get(0).getStatus();
            int renameStatus = replies.get(1).getStatus();
            assertThat(List.of(moveStatus, renameStatus).stream().sorted().toList())
                    .as("ronda %d: mover=%d renombrar=%d", round, moveStatus, renameStatus)
                    .containsExactly(200, 422);
            boolean renamed = categoryName(cat).equals("Combos");
            assertThat(renamed).as("ronda %d: el rename gana ⇔ renombrar=200", round).isEqualTo(renameStatus == 200);
            long miembroEnCombos = count("SELECT count(*) FROM combo_component cc JOIN product p ON p.id = "
                    + "cc.component_id JOIN category c ON c.id = p.category_id WHERE lower(c.name) = 'combos'");
            assertThat(miembroEnCombos).as("ronda %d: ningún miembro en Combos", round).isZero();
            as(get(PRODUCTS + "/" + comboA + "/combo"), null).andExpect(status().isOk());
            call(put(PRODUCTS + "/" + comboA + "/combo"), body(List.of()));
            jdbcTemplate.update("UPDATE category SET name = ? WHERE id = ?", "Vinos S4 " + round, cat);
        }
    }

    private Map<String, Object> productBodyIn(String name, String category) {
        Map<String, Object> body = productBody(name, null, false, true);
        body.put("categoryId", categoryId(category));
        return body;
    }

    private long createIn(String name, String category) throws Exception {
        String response = as(post(PRODUCTS), productBodyIn(name, category)).andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString();
        return json.readTree(response).get("id").asLong();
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
