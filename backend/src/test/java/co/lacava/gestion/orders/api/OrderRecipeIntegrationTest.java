package co.lacava.gestion.orders.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import co.lacava.gestion.inventory.application.InventoryService;
import co.lacava.gestion.support.IntegrationTest;
import co.lacava.gestion.users.application.UserService;
import co.lacava.gestion.users.domain.Role;
import tools.jackson.databind.ObjectMapper;

/** P6 (S4-S9): descuento de insumos de la receta al crear el pedido, con los 9 casos pedidos. */
class OrderRecipeIntegrationTest extends IntegrationTest {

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
    private long mozzarella;
    private long tomato;
    private long board;
    private long bruschetta;
    private long mozzEarly;
    private long mozzLate;
    private long tomatoLot;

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
        // Insumos: no vendibles, con control de existencias y unidad base entera.
        mozzarella = product("Mozzarella", "g", true, false);
        tomato = product("Tomate", "g", true, false);
        // Preparaciones: vendibles, sin control propio, con receta.
        board = product("Mini tabla", null, false, true);
        bruschetta = product("Bruschetta", null, false, true);
        mozzEarly = inventory.receiveLot(mozzarella, 100, TODAY.plusDays(5), null, adminId).id();
        mozzLate = inventory.receiveLot(mozzarella, 500, TODAY.plusDays(30), null, adminId).id();
        tomatoLot = inventory.receiveLot(tomato, 1000, TODAY.plusDays(10), null, adminId).id();
        recipe(board, line(mozzarella, 60), line(tomato, 20));
        recipe(bruschetta, line(tomato, 50));
        jdbcTemplate.update("DELETE FROM stock_movement");
    }

    @Test
    @DisplayName("S5 receta simple: crear el pedido descuenta el insumo del lote FEFO y deja el SALE del insumo con el pedido")
    void simpleRecipe() throws Exception {
        long order = createOrder(Map.of(bruschetta, 1));

        assertThat(availableOf(tomatoLot)).isEqualTo(950);
        List<Map<String, Object>> sales = jdbcTemplate.queryForList(
                "SELECT product_id, lot_id, quantity, order_id, user_id, created_at FROM stock_movement WHERE type = 'SALE'");
        assertThat(sales).hasSize(1);
        assertThat(((Number) sales.get(0).get("product_id")).longValue()).isEqualTo(tomato);
        assertThat(((Number) sales.get(0).get("lot_id")).longValue()).isEqualTo(tomatoLot);
        assertThat(((Number) sales.get(0).get("quantity")).intValue()).isEqualTo(-50);
        assertThat(((Number) sales.get(0).get("order_id")).longValue()).isEqualTo(order);
        assertThat(((Number) sales.get(0).get("user_id")).longValue()).isEqualTo(adminId);
        assertThat(sales.get(0).get("created_at")).hasToString(java.sql.Timestamp.from(NOW).toString());
        // S7: order_item_lot vincula el ítem de la preparación con el lote del insumo.
        assertThat(jdbcTemplate.queryForList("""
                SELECT oi.product_id AS prep, oil.lot_id, oil.quantity FROM order_item_lot oil
                JOIN order_item oi ON oi.id = oil.order_item_id""")).extracting(r -> ((Number) r.get("prep")).longValue(),
                r -> ((Number) r.get("lot_id")).longValue(), r -> ((Number) r.get("quantity")).intValue())
                .containsExactly(tuple(bruschetta, tomatoLot, 50));
    }

    @Test
    @DisplayName("S5 varias unidades: cantidad del ítem × cantidad de la línea, repartida en FEFO entre lotes del insumo")
    void severalUnitsAcrossLots() throws Exception {
        createOrder(Map.of(board, 3));   // 3 × 60 g de mozzarella = 180: 100 del lote que vence antes y 80 del otro

        assertThat(availableOf(mozzEarly)).isZero();
        assertThat(availableOf(mozzLate)).isEqualTo(420);
        assertThat(availableOf(tomatoLot)).isEqualTo(940);
        assertThat(jdbcTemplate.queryForList("""
                SELECT lot_id, quantity FROM order_item_lot WHERE lot_id IN (?, ?) ORDER BY lot_id""", mozzEarly,
                mozzLate)).extracting(r -> ((Number) r.get("lot_id")).longValue(),
                        r -> ((Number) r.get("quantity")).intValue())
                .containsExactly(tuple(mozzEarly, 100), tuple(mozzLate, 80));
    }

    @Test
    @DisplayName("S5 varios ingredientes: cada insumo de la receta se descuenta y deja su movimiento")
    void severalIngredients() throws Exception {
        createOrder(Map.of(board, 2));

        assertThat(availableOf(mozzEarly)).isZero();
        assertThat(availableOf(mozzLate)).isEqualTo(480);
        assertThat(availableOf(tomatoLot)).isEqualTo(960);
        assertThat(jdbcTemplate.queryForList(
                "SELECT product_id, sum(quantity) AS q FROM stock_movement WHERE type = 'SALE' GROUP BY product_id ORDER BY product_id"))
                .extracting(r -> ((Number) r.get("product_id")).longValue(), r -> ((Number) r.get("q")).intValue())
                .containsExactly(tuple(mozzarella, -120), tuple(tomato, -40));
    }

    @Test
    @DisplayName("S5 la demanda se suma por insumo entre preparaciones y se consume una vez (un movimiento por lote tocado)")
    void demandIsAggregatedPerIngredient() throws Exception {
        long order = createOrder(Map.of(board, 1, bruschetta, 2));   // tomate: 20 + 100 = 120 en un solo lote

        assertThat(availableOf(tomatoLot)).isEqualTo(880);
        assertThat(count("SELECT count(*) FROM stock_movement WHERE type = 'SALE' AND product_id = " + tomato))
                .isEqualTo(1);
        assertThat(count("SELECT -quantity FROM stock_movement WHERE type = 'SALE' AND product_id = " + tomato))
                .isEqualTo(120);
        // Cada ítem conserva su parte en order_item_lot.
        assertThat(count("SELECT sum(oil.quantity) FROM order_item_lot oil WHERE oil.lot_id = " + tomatoLot))
                .isEqualTo(120);
        assertThat(count("SELECT count(*) FROM order_item_lot oil JOIN order_item oi ON oi.id = oil.order_item_id "
                + "WHERE oi.order_id = " + order + " AND oil.lot_id = " + tomatoLot)).isEqualTo(2);
    }

    @Test
    @DisplayName("S8 reintento con la misma Idempotency-Key: una sola creación y los insumos se descuentan una vez")
    void idempotentRetryDoesNotConsumeAgain() throws Exception {
        Map<String, Object> body = orderBody(Map.of(board, 1));
        MockHttpServletResponse first = call("admin", post(ORDERS), body, "key-1");
        MockHttpServletResponse retry = call("admin", post(ORDERS), body, "key-1");

        assertThat(first.getStatus()).isEqualTo(201);
        assertThat(retry.getStatus()).isEqualTo(201);
        assertThat(retry.getHeader("Idempotency-Replayed")).isEqualTo("true");
        assertThat(retry.getContentAsString()).isEqualTo(first.getContentAsString());
        assertThat(count("SELECT count(*) FROM customer_order")).isEqualTo(1);
        assertThat(availableOf(tomatoLot)).isEqualTo(980);
        assertThat(availableOf(mozzEarly)).isEqualTo(40);
        assertThat(count("SELECT count(*) FROM stock_movement WHERE type = 'SALE'")).isEqualTo(2);
    }

    @Test
    @DisplayName("S6 stock insuficiente de un insumo: 422 con el mensaje pedido, sin pedido ni movimientos ni cambios de lote")
    void insufficientIngredientRejectsWholeOrder() throws Exception {
        // 11 mini tablas necesitan 660 g de mozzarella; hay 600. El tomate (220) alcanza y no debe quedar descontado.
        as("admin", post(ORDERS), orderBody(Map.of(board, 11)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(
                        "No hay suficiente de Mozzarella para Mini tabla: se necesitan 660 g y hay 600."));

        assertNothingSaved();
        assertThat(availableOf(mozzEarly)).isEqualTo(100);
        assertThat(availableOf(mozzLate)).isEqualTo(500);
        assertThat(availableOf(tomatoLot)).isEqualTo(1000);
    }

    @Test
    @DisplayName("S6 con el insumo de id mayor corto: 422 con el mensaje de ese insumo y nada cambia en el otro")
    void shortLaterIngredientChangesNothing() throws Exception {
        // Falta el tomate (id mayor que la mozzarella): ningún insumo debe quedar descontado.
        jdbcTemplate.update("UPDATE stock_lot SET quantity_available = 10 WHERE id = ?", tomatoLot);
        as("admin", post(ORDERS), orderBody(Map.of(board, 1)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(
                        "No hay suficiente de Tomate para Mini tabla: se necesitan 20 g y hay 10."));

        assertNothingSaved();
        assertThat(availableOf(mozzEarly)).isEqualTo(100);
        assertThat(availableOf(mozzLate)).isEqualTo(500);
    }

    @Test
    @DisplayName("S4 un producto sin receta se vende como hoy: no toca ningún insumo")
    void productWithoutRecipeSellsAsToday() throws Exception {
        long plain = product("Combo sin receta", null, false, true);
        long order = createOrder(Map.of(plain, 2));

        assertThat(order).isPositive();
        assertThat(count("SELECT count(*) FROM stock_movement")).isZero();
        assertThat(count("SELECT count(*) FROM order_item_lot")).isZero();
        assertThat(availableOf(mozzEarly)).isEqualTo(100);
        assertThat(availableOf(tomatoLot)).isEqualTo(1000);
    }

    @Test
    @DisplayName("S4 un producto directo con control de existencias sigue descontando sus propios lotes")
    void directTrackedProductStillConsumesItself() throws Exception {
        long wine = product("Vino", "ml", true, true);
        long wineLot = inventory.receiveLot(wine, 10, TODAY.plusDays(30), null, adminId).id();
        createOrder(Map.of(wine, 3, bruschetta, 1));

        assertThat(availableOf(wineLot)).isEqualTo(7);
        assertThat(availableOf(tomatoLot)).isEqualTo(950);
    }

    @Test
    @DisplayName("S5 un producto directo con control que también es insumo de otra preparación del pedido: demanda sumada, un consume")
    void directTrackedIngredientAlsoUsedByRecipeIsAggregated() throws Exception {
        long cheese = product("Queso", "g", true, true);
        long cheeseLot = inventory.receiveLot(cheese, 100, TODAY.plusDays(30), null, adminId).id();
        long cheeseBoard = product("Tabla de queso", null, false, true);
        recipe(cheeseBoard, line(cheese, 30));
        jdbcTemplate.update("DELETE FROM stock_movement");

        long order = createOrder(Map.of(cheese, 2, cheeseBoard, 1));   // 2 directos + 30 de la receta = 32

        assertThat(availableOf(cheeseLot)).isEqualTo(68);
        assertThat(jdbcTemplate.queryForList(
                "SELECT lot_id, quantity FROM stock_movement WHERE type = 'SALE' AND product_id = ?", cheese))
                .extracting(r -> ((Number) r.get("lot_id")).longValue(), r -> ((Number) r.get("quantity")).intValue())
                .containsExactly(tuple(cheeseLot, -32));
        assertThat(jdbcTemplate.queryForList("""
                SELECT oi.product_id AS item, oil.lot_id, oil.quantity FROM order_item_lot oil
                JOIN order_item oi ON oi.id = oil.order_item_id WHERE oi.order_id = ? ORDER BY oil.quantity""", order))
                .extracting(r -> ((Number) r.get("item")).longValue(), r -> ((Number) r.get("lot_id")).longValue(),
                        r -> ((Number) r.get("quantity")).intValue())
                .containsExactly(tuple(cheese, cheeseLot, 2), tuple(cheeseBoard, cheeseLot, 30));
    }

    @Test
    @DisplayName("S6 producto directo que también es insumo: si la suma no alcanza, 422 con la suma y rollback total")
    void directTrackedIngredientShortWithSumRollsBack() throws Exception {
        long cheese = product("Queso", "g", true, true);
        long cheeseLot = inventory.receiveLot(cheese, 31, TODAY.plusDays(30), null, adminId).id();
        long cheeseBoard = product("Tabla de queso", null, false, true);
        recipe(cheeseBoard, line(cheese, 30));
        jdbcTemplate.update("DELETE FROM stock_movement");

        as("admin", post(ORDERS), orderBody(Map.of(cheese, 2, cheeseBoard, 1)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(
                        "No hay suficiente de Queso para Tabla de queso: se necesitan 32 g y hay 31."));

        assertNothingSaved();
        assertThat(availableOf(cheeseLot)).isEqualTo(31);
    }

    @Test
    @DisplayName("S7 cancelar devuelve cada cantidad al lote exacto del insumo con ORDER_CANCEL_RETURN del insumo, una sola vez")
    void cancelReturnsToExactIngredientLotsOnce() throws Exception {
        long order = createOrder(Map.of(board, 3));
        assertThat(availableOf(mozzEarly)).isZero();
        assertThat(availableOf(mozzLate)).isEqualTo(420);

        // Cambiar la receta después de vender no altera lo que se devuelve.
        recipe(board, line(mozzarella, 5));
        as("camila", post(ORDERS + "/" + order + "/cancel"), Map.of("reason", "Cliente se fue"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));

        assertThat(availableOf(mozzEarly)).isEqualTo(100);
        assertThat(availableOf(mozzLate)).isEqualTo(500);
        assertThat(availableOf(tomatoLot)).isEqualTo(1000);
        assertThat(jdbcTemplate.queryForList("""
                SELECT product_id, lot_id, quantity FROM stock_movement WHERE type = 'ORDER_CANCEL_RETURN'
                ORDER BY product_id, lot_id""")).extracting(r -> ((Number) r.get("product_id")).longValue(),
                        r -> ((Number) r.get("lot_id")).longValue(), r -> ((Number) r.get("quantity")).intValue())
                .containsExactly(tuple(mozzarella, mozzEarly, 100), tuple(mozzarella, mozzLate, 80),
                        tuple(tomato, tomatoLot, 60));

        as("camila", post(ORDERS + "/" + order + "/cancel"), Map.of("reason", "Otra vez"))
                .andExpect(status().isConflict());
        assertThat(availableOf(mozzLate)).isEqualTo(500);
        assertThat(count("SELECT count(*) FROM stock_movement WHERE type = 'ORDER_CANCEL_RETURN'")).isEqualTo(3);
    }

    @Test
    @DisplayName("S9 un insumo no vendible se usa en recetas pero no se puede pedir directo (409)")
    void nonSellableIngredientCannotBeOrdered() throws Exception {
        createOrder(Map.of(bruschetta, 1));
        as("admin", post(ORDERS), orderBody(Map.of(tomato, 1))).andExpect(status().isConflict());
        assertThat(availableOf(tomatoLot)).isEqualTo(950);
    }

    @Test
    @DisplayName("S9 saldo final: lotes = inicial - consumo esperado tras varios pedidos y una cancelación")
    void finalBalanceMatchesExpectedConsumption() throws Exception {
        createOrder(Map.of(board, 2, bruschetta, 1));          // mozz 120, tomate 40 + 50 = 90
        long second = createOrder(Map.of(bruschetta, 4));      // tomate 200
        createOrder(Map.of(board, 1));                          // mozz 60, tomate 20
        as("camila", post(ORDERS + "/" + second + "/cancel"), Map.of("reason", "Error")).andExpect(status().isOk());

        // mozzarella: 600 - 120 - 60 = 420; tomate: 1000 - 90 - 20 = 890
        assertThat(count("SELECT sum(quantity_available) FROM stock_lot WHERE product_id = " + mozzarella))
                .isEqualTo(420);
        assertThat(count("SELECT sum(quantity_available) FROM stock_lot WHERE product_id = " + tomato)).isEqualTo(890);
        assertThat(count("SELECT -sum(quantity) FROM stock_movement WHERE product_id = " + tomato)).isEqualTo(110);
    }

    // ---------- apoyo ----------

    private void assertNothingSaved() {
        assertThat(count("SELECT count(*) FROM customer_order")).isZero();
        assertThat(count("SELECT count(*) FROM order_item")).isZero();
        assertThat(count("SELECT count(*) FROM order_item_lot")).isZero();
        assertThat(count("SELECT count(*) FROM stock_movement")).isZero();
    }

    private long createOrder(Map<Long, Integer> quantities) throws Exception {
        return idOf(as("admin", post(ORDERS), orderBody(quantities)).andExpect(status().isCreated()));
    }

    private Map<String, Object> orderBody(Map<Long, Integer> quantities) {
        List<Map<String, Object>> items = quantities.entrySet().stream()
                .<Map<String, Object>>map(e -> Map.of("productId", e.getKey(), "quantity", e.getValue())).toList();
        Map<String, Object> body = new HashMap<>();
        body.put("tableId", table);
        body.put("waiterId", lauraId);
        body.put("items", items);
        return body;
    }

    private long product(String name, String unit, boolean tracksStock, boolean sellable) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("categoryId", categoryId("Carta"));
        body.put("price", 15000);
        body.put("tracksStock", tracksStock);
        body.put("sellable", sellable);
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
        request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return mockMvc.perform(request);
    }

    private MockHttpServletResponse call(String user, MockHttpServletRequestBuilder request, Object body, String key)
            throws Exception {
        request.header("Authorization", "Bearer " + tokens.get(user)).header("Idempotency-Key", key);
        request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return mockMvc.perform(request).andReturn().getResponse();
    }

    private String tokenOf(String username) throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", username + "123"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("token").asString();
    }
}
