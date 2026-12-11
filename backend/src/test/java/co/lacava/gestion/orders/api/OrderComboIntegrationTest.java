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
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * P7 Ola 2: selección de opciones en el pedido, descuento de existencias por componentes y comanda. Fixture:
 * queso (insumo, 2 lotes), jamón (insumo), tapa (receta queso 2 + jamón 1), tabla (receta queso 3), cervezas A y B
 * (controlan existencias) y combos: «Cerveza y tapa» (tapa fija + grupo Cerveza A|B), «Tapa y tabla» (ambas fijas,
 * comparten el queso) y «Tabla y cerveza» (tabla fija + grupo Cerveza solo A).
 */
class OrderComboIntegrationTest extends IntegrationTest {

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
    private long ham;
    private long tapa;
    private long board;
    private long beerA;
    private long beerB;
    private long beerAndTapa;
    private long tapaAndBoard;
    private long boardAndBeer;
    private long cheeseEarly;
    private long cheeseLate;
    private long beerALot;
    private long beerBLot;
    private long groupBeer;
    private long groupBoardBeer;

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
        cheese = product("Queso", "g", true, false);
        ham = product("Jamón", "g", true, false);
        tapa = product("Tapa española", null, false, true);
        board = product("Tabla de quesos", null, false, true);
        beerA = product("Cerveza A", null, true, true);
        beerB = product("Cerveza B", null, true, true);
        beerAndTapa = product("Cerveza y tapa", null, false, true);
        tapaAndBoard = product("Tapa y tabla", null, false, true);
        boardAndBeer = product("Tabla y cerveza", null, false, true);
        cheeseEarly = inventory.receiveLot(cheese, 10, TODAY.plusDays(5), null, adminId).id();
        cheeseLate = inventory.receiveLot(cheese, 100, TODAY.plusDays(30), null, adminId).id();
        inventory.receiveLot(ham, 100, TODAY.plusDays(10), null, adminId);
        beerALot = inventory.receiveLot(beerA, 20, TODAY.plusDays(60), null, adminId).id();
        beerBLot = inventory.receiveLot(beerB, 20, TODAY.plusDays(60), null, adminId).id();
        recipe(tapa, line(cheese, 2), line(ham, 1));
        recipe(board, line(cheese, 3));
        JsonNode first = combo(beerAndTapa, List.of(comp(tapa, 1)), List.of(group("Cerveza", opt(beerA), opt(beerB))));
        groupBeer = first.get("groups").get(0).get("id").asLong();
        combo(tapaAndBoard, List.of(comp(tapa, 1), comp(board, 1)), List.of());
        JsonNode third = combo(boardAndBeer, List.of(comp(board, 1)), List.of(group("Cerveza", opt(beerA))));
        groupBoardBeer = third.get("groups").get(0).get("id").asLong();
    }

    // ---------- GET /combos/{id}/options ----------

    @Test
    @DisplayName("Opciones para el pedido: ADMIN, CASHIER y WAITER leen; sin token 401")
    void optionsRoles() throws Exception {
        for (String user : List.of("admin", "camila", "laura")) {
            as(user, get("/api/v1/combos/" + beerAndTapa + "/options"), null).andExpect(status().isOk())
                    .andExpect(jsonPath("$.productId").value(beerAndTapa))
                    .andExpect(jsonPath("$.name").value("Cerveza y tapa"))
                    .andExpect(jsonPath("$.components[0].productId").value(tapa))
                    .andExpect(jsonPath("$.components[0].name").value("Tapa española"))
                    .andExpect(jsonPath("$.components[0].quantity").value(1))
                    .andExpect(jsonPath("$.groups[0].id").value(groupBeer))
                    .andExpect(jsonPath("$.groups[0].name").value("Cerveza"))
                    .andExpect(jsonPath("$.groups[0].options[0].productId").value(beerA))
                    .andExpect(jsonPath("$.groups[0].options[0].orderable").value(true))
                    .andExpect(jsonPath("$.groups[0].options[1].productId").value(beerB));
        }
        mockMvc.perform(get("/api/v1/combos/" + beerAndTapa + "/options")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Opciones para el pedido: solo opciones activas, orderable según existencia y retiro, sin composición listas vacías, 404")
    void optionsActiveOrderableEmptyAndNotFound() throws Exception {
        combo(beerAndTapa, List.of(comp(tapa, 1)), List.of(group("Cerveza", opt(beerA), optInactive(beerB))));
        as("laura", get("/api/v1/combos/" + beerAndTapa + "/options"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[0].options.length()").value(1))
                .andExpect(jsonPath("$.groups[0].options[0].productId").value(beerA));

        combo(beerAndTapa, List.of(comp(tapa, 1)), List.of(group("Cerveza", opt(beerA), opt(beerB))));
        jdbcTemplate.update("UPDATE stock_lot SET quantity_available = 0 WHERE id = ?", beerBLot);
        as("laura", get("/api/v1/combos/" + beerAndTapa + "/options"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[0].options[0].orderable").value(true))
                .andExpect(jsonPath("$.groups[0].options[1].orderable").value(false));
        jdbcTemplate.update("UPDATE product SET active = false WHERE id = ?", beerA);
        as("laura", get("/api/v1/combos/" + beerAndTapa + "/options"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[0].options[0].orderable").value(false));

        as("laura", get("/api/v1/combos/" + tapa + "/options"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.components.length()").value(0))
                .andExpect(jsonPath("$.groups.length()").value(0));
        as("laura", get("/api/v1/combos/999999/options"), null).andExpect(status().isNotFound());
    }

    // ---------- descuento ----------

    @Test
    @DisplayName("Cerveza y tapa: descuenta la cerveza elegida y no la otra, y los insumos de la tapa; precio sin cambio")
    void chosenBeerAndFixedComponent() throws Exception {
        JsonNode order = createOrder(item(beerAndTapa, 1, sel(groupBeer, beerB)));

        assertThat(availableOf(beerBLot)).isEqualTo(19);
        assertThat(availableOf(beerALot)).isEqualTo(20);
        assertThat(totalOf(cheese)).isEqualTo(108);
        assertThat(totalOf(ham)).isEqualTo(99);
        assertThat(order.get("items").get(0).get("unitPrice").decimalValue()).isEqualByComparingTo("15000");
        assertThat(count("SELECT count(*) FROM stock_movement WHERE type = 'SALE'")).isEqualTo(3);
    }

    @Test
    @DisplayName("La misma tapa vendida sola y dentro de dos combos: la demanda se suma por insumo y se consume una vez")
    void sameTapaAloneAndInTwoCombos() throws Exception {
        createOrder(item(tapa, 1, null), item(beerAndTapa, 1, sel(groupBeer, beerA)), item(tapaAndBoard, 1, null));

        // queso: tapa sola 2 + combo 2 + (tapa 2 + tabla 3) = 9; jamón: 1 + 1 + 1 = 3
        assertThat(totalOf(cheese)).isEqualTo(110 - 9);
        assertThat(totalOf(ham)).isEqualTo(97);
        assertThat(count("SELECT count(*) FROM stock_movement WHERE type = 'SALE' AND product_id = " + cheese))
                .isEqualTo(1);
        assertThat(availableOf(beerALot)).isEqualTo(19);
    }

    @Test
    @DisplayName("Dos componentes del mismo combo con el mismo insumo: sin violar la PK de order_item_lot, una fila por (ítem, lote), suma correcta, FEFO y cancelación exacta")
    void twoComponentsShareIngredientAndCancelReturnsExact() throws Exception {
        // «Tapa y tabla» ×2: queso (2 + 3) × 2 = 10 → lote que vence antes (10) agotado; jamón 2.
        JsonNode order = createOrder(item(tapaAndBoard, 2, null));

        assertThat(availableOf(cheeseEarly)).isZero();
        assertThat(availableOf(cheeseLate)).isEqualTo(100);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT order_item_id, lot_id, quantity FROM order_item_lot ORDER BY lot_id");
        // queso en un lote + jamón en otro: nunca dos filas con el mismo (ítem, lote)
        assertThat(rows).extracting(r -> ((Number) r.get("lot_id")).longValue(),
                r -> ((Number) r.get("quantity")).intValue()).contains(tuple(cheeseEarly, 10));
        assertThat(count("SELECT count(*) FROM (SELECT order_item_id, lot_id FROM order_item_lot "
                + "GROUP BY 1, 2 HAVING count(*) > 1) d")).isZero();
        assertThat(count("SELECT sum(quantity) FROM order_item_lot")).isEqualTo(12);
        assertThat(count("SELECT count(*) FROM stock_movement WHERE type = 'SALE' AND product_id = " + cheese))
                .isEqualTo(1);

        as("camila", post(ORDERS + "/" + order.get("id").asLong() + "/cancel"), Map.of("reason", "Error"))
                .andExpect(status().isOk());
        assertThat(availableOf(cheeseEarly)).isEqualTo(10);
        assertThat(availableOf(cheeseLate)).isEqualTo(100);
        assertThat(totalOf(ham)).isEqualTo(100);
        // una devolución por lote tocado, una sola vez
        assertThat(count("SELECT count(*) FROM stock_movement WHERE type = 'ORDER_CANCEL_RETURN'")).isEqualTo(2);
        as("camila", post(ORDERS + "/" + order.get("id").asLong() + "/cancel"), Map.of("reason", "Otra"))
                .andExpect(status().isConflict());
        assertThat(totalOf(cheese)).isEqualTo(110);
    }

    @Test
    @DisplayName("Insumo compartido repartido en dos lotes (FEFO): una fila (ítem, lote) por lote y la cancelación devuelve cada lote exacto")
    void sharedIngredientSplitsAcrossLotsFefo() throws Exception {
        // 3 combos ×1 = queso 15: 10 del lote temprano + 5 del tardío, repartidos entre los ítems.
        JsonNode order = createOrder(item(tapaAndBoard, 1, null), item(tapaAndBoard, 2, null));

        assertThat(availableOf(cheeseEarly)).isZero();
        assertThat(availableOf(cheeseLate)).isEqualTo(95);
        assertThat(count("SELECT count(*) FROM (SELECT order_item_id, lot_id FROM order_item_lot "
                + "GROUP BY 1, 2 HAVING count(*) > 1) d")).isZero();
        assertThat(count("SELECT sum(quantity) FROM order_item_lot WHERE lot_id IN (" + cheeseEarly + ", "
                + cheeseLate + ")")).isEqualTo(15);
        as("camila", post(ORDERS + "/" + order.get("id").asLong() + "/cancel"), Map.of("reason", "Error"))
                .andExpect(status().isOk());
        assertThat(availableOf(cheeseEarly)).isEqualTo(10);
        assertThat(availableOf(cheeseLate)).isEqualTo(100);
    }

    @Test
    @DisplayName("Cantidad N con una selección: la misma opción para las N unidades")
    void quantityNSameSelection() throws Exception {
        JsonNode order = createOrder(item(beerAndTapa, 3, sel(groupBeer, beerA)));

        assertThat(availableOf(beerALot)).isEqualTo(17);
        assertThat(availableOf(beerBLot)).isEqualTo(20);
        assertThat(totalOf(cheese)).isEqualTo(104);
        assertThat(order.get("items").get(0).get("quantity").asInt()).isEqualTo(3);
        assertThat(order.get("items").get(0).get("selections").size()).isEqualTo(1);
    }

    @Test
    @DisplayName("Líneas separadas del mismo combo con selecciones distintas: cada una descuenta su cerveza")
    void separateLinesDifferentSelections() throws Exception {
        JsonNode order = createOrder(item(beerAndTapa, 1, sel(groupBeer, beerA)),
                item(beerAndTapa, 1, sel(groupBeer, beerB)));

        assertThat(order.get("items").size()).isEqualTo(2);
        assertThat(order.get("items").get(0).get("selections").get(0).get("productName").asString())
                .isEqualTo("Cerveza A");
        assertThat(order.get("items").get(1).get("selections").get(0).get("productName").asString())
                .isEqualTo("Cerveza B");
        assertThat(availableOf(beerALot)).isEqualTo(19);
        assertThat(availableOf(beerBLot)).isEqualTo(19);
        assertThat(totalOf(cheese)).isEqualTo(106);
        assertThat(count("SELECT count(*) FROM order_item_selection")).isEqualTo(2);
    }

    // ---------- selecciones: validación ----------

    @Test
    @DisplayName("Selecciones inválidas → 422 y nada guardado: opción fuera del grupo, falta una, grupo repetido o desconocido, selecciones sin grupos")
    void invalidSelectionsAreRejected() throws Exception {
        // opción que no pertenece al grupo (cerveza B no está en el grupo de «Tabla y cerveza»)
        rejected(item(boardAndBeer, 1, sel(groupBoardBeer, beerB)));
        // falta la selección requerida
        rejected(item(beerAndTapa, 1, null));
        // grupo repetido
        rejected(item(beerAndTapa, 1, sel(groupBeer, beerA), sel(groupBeer, beerB)));
        // grupo desconocido
        rejected(item(beerAndTapa, 1, sel(999999, beerA)));
        rejected(item(beerAndTapa, 1, sel(groupBeer, beerA), sel(groupBoardBeer, beerA)));
        // selecciones en un producto sin grupos y en un combo solo con componentes fijos
        rejected(item(tapa, 1, sel(groupBeer, beerA)));
        rejected(item(tapaAndBoard, 1, sel(groupBeer, beerA)));
        assertNothingSaved();
    }

    @Test
    @DisplayName("Selección sin groupId o sin productId → 400 con errors[] por campo")
    void incompleteSelectionIs400() throws Exception {
        Map<String, Object> nullGroup = new HashMap<>();
        nullGroup.put("groupId", null);
        nullGroup.put("productId", beerA);
        Map<String, Object> body = body(List.of(Map.of("productId", beerAndTapa, "quantity", 1,
                "selections", List.of(nullGroup))));
        as("admin", post(ORDERS), body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("items[0].selections[0].groupId"));
        assertNothingSaved();
    }

    @Test
    @DisplayName("Opción no pedible (retirada) → 422; componente fijo retirado o fuera de temporada → 422 sin pedido parcial")
    void notOrderablePartsRejectWholeOrder() throws Exception {
        jdbcTemplate.update("UPDATE product SET active = false WHERE id = ?", beerB);
        rejected(item(beerAndTapa, 1, sel(groupBeer, beerB)));
        assertNothingSaved();
        // el componente fijo retirado bloquea el combo con un mensaje claro (setActive(false) sigue permitido)
        jdbcTemplate.update("UPDATE product SET active = false WHERE id = ?", tapa);
        as("admin", post(ORDERS), body(List.of(item(beerAndTapa, 1, sel(groupBeer, beerA))))).andExpect(
                status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Tapa española")))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Cerveza y tapa")));
        assertNothingSaved();
        assertThat(availableOf(beerALot)).isEqualTo(20);
        // fuera de temporada
        jdbcTemplate.update("UPDATE product SET active = true, season_name = 'Navidad', season_until = ? WHERE id = ?",
                TODAY.minusDays(1), tapa);
        rejected(item(beerAndTapa, 1, sel(groupBeer, beerA)));
        assertNothingSaved();
    }

    @Test
    @DisplayName("Un componente que dejó de ser vendible rechaza el pedido completo con 422")
    void nonSellableComponentRejectsOrder() throws Exception {
        jdbcTemplate.update("UPDATE product SET sellable = false WHERE id = ?", tapa);
        as("admin", post(ORDERS), body(List.of(item(beerAndTapa, 1, sel(groupBeer, beerA)))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Tapa española")));
        assertNothingSaved();
    }

    // ---------- stock insuficiente ----------

    @Test
    @DisplayName("Stock insuficiente de un insumo de un componente: 422 sin pedido parcial ni consumo")
    void insufficientIngredientOfComponent() throws Exception {
        jdbcTemplate.update("UPDATE stock_lot SET quantity_available = 1 WHERE id = ?", cheeseEarly);
        jdbcTemplate.update("UPDATE stock_lot SET quantity_available = 2 WHERE id = ?", cheeseLate);
        // tapa necesita queso 2 ×2 = 4 y hay 3; la cerveza (hay) no debe quedar descontada
        as("admin", post(ORDERS), body(List.of(item(beerAndTapa, 2, sel(groupBeer, beerA)))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Queso")))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Tapa española")));
        assertNothingSaved();
        assertThat(availableOf(beerALot)).isEqualTo(20);
    }

    @Test
    @DisplayName("Stock insuficiente de la opción elegida: 422 sin pedido parcial; con otra opción sí alcanza")
    void insufficientChosenOption() throws Exception {
        jdbcTemplate.update("UPDATE stock_lot SET quantity_available = 1 WHERE id = ?", beerBLot);
        as("admin", post(ORDERS), body(List.of(item(beerAndTapa, 2, sel(groupBeer, beerB)))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Cerveza B")));
        assertNothingSaved();
        assertThat(totalOf(cheese)).isEqualTo(110);
        createOrder(item(beerAndTapa, 2, sel(groupBeer, beerA)));
        assertThat(availableOf(beerALot)).isEqualTo(18);
    }

    @Test
    @DisplayName("La demanda del pedido se suma entre líneas: dos líneas que juntas superan el insumo se rechazan completas")
    void demandSummedAcrossLines() throws Exception {
        jdbcTemplate.update("UPDATE stock_lot SET quantity_available = 4 WHERE id = ?", cheeseEarly);
        jdbcTemplate.update("UPDATE stock_lot SET quantity_available = 0 WHERE id = ?", cheeseLate);
        // cada tapa necesita 2: tres tapas (6) no alcanzan aunque cada línea por separado sí
        as("admin", post(ORDERS), body(List.of(item(tapa, 1, null), item(beerAndTapa, 1, sel(groupBeer, beerA)),
                item(tapa, 1, null)))).andExpect(status().isUnprocessableContent());
        assertNothingSaved();
    }

    // ---------- selecciones visibles ----------

    @Test
    @DisplayName("Las selecciones salen en el detalle del pedido y en el tablero de cocina con los nombres conservados tras renombrar")
    void selectionsInDetailAndKitchenWithSnapshotNames() throws Exception {
        long orderId = createOrder(item(beerAndTapa, 1, sel(groupBeer, beerB))).get("id").asLong();
        jdbcTemplate.update("UPDATE product SET name = 'Cerveza renombrada' WHERE id = ?", beerB);
        jdbcTemplate.update("UPDATE combo_option_group SET name = 'Otro nombre' WHERE id = ?", groupBeer);

        as("admin", get(ORDERS + "/" + orderId), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].selections[0].groupName").value("Cerveza"))
                .andExpect(jsonPath("$.items[0].selections[0].productId").value(beerB))
                .andExpect(jsonPath("$.items[0].selections[0].productName").value("Cerveza B"));
        as("admin", get("/api/v1/kitchen/board"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].items[0].selections[0].groupName").value("Cerveza"))
                .andExpect(jsonPath("$[0].items[0].selections[0].productName").value("Cerveza B"));
        // un ítem sin selecciones trae la lista vacía
        long plain = createOrder(item(tapa, 1, null)).get("id").asLong();
        as("admin", get(ORDERS + "/" + plain), null).andExpect(jsonPath("$.items[0].selections.length()").value(0));
    }

    // ---------- idempotencia ----------

    @Test
    @DisplayName("Misma Idempotency-Key y mismas selecciones: una sola creación y un solo descuento; otra selección → 422")
    void idempotencyIncludesSelections() throws Exception {
        Map<String, Object> body = body(List.of(item(beerAndTapa, 1, sel(groupBeer, beerA))));
        MockHttpServletResponse first = call("admin", post(ORDERS), body, "combo-1");
        MockHttpServletResponse retry = call("admin", post(ORDERS), body, "combo-1");
        assertThat(first.getStatus()).isEqualTo(201);
        assertThat(retry.getStatus()).isEqualTo(201);
        assertThat(retry.getHeader("Idempotency-Replayed")).isEqualTo("true");
        assertThat(retry.getContentAsString()).isEqualTo(first.getContentAsString());
        assertThat(count("SELECT count(*) FROM customer_order")).isEqualTo(1);
        assertThat(availableOf(beerALot)).isEqualTo(19);
        assertThat(totalOf(cheese)).isEqualTo(108);

        MockHttpServletResponse other = call("admin", post(ORDERS),
                body(List.of(item(beerAndTapa, 1, sel(groupBeer, beerB)))), "combo-1");
        assertThat(other.getStatus()).isEqualTo(422);
        assertThat(count("SELECT count(*) FROM customer_order")).isEqualTo(1);
        assertThat(availableOf(beerBLot)).isEqualTo(20);
    }

    // ---------- concurrencia ----------

    @Test
    @DisplayName("Carrera por las últimas existencias con un combo: uno 201 y otro 422, nunca negativo y Σ lotes = Σ movimientos")
    void raceForLastUnits() throws Exception {
        jdbcTemplate.update("UPDATE stock_lot SET quantity_available = 0 WHERE id = ?", beerALot);
        jdbcTemplate.update("DELETE FROM stock_movement WHERE product_id = ?", beerA);
        for (int round = 0; round < 6; round++) {
            inventory.receiveLot(beerA, 1, TODAY.plusDays(60), null, adminId);
            Map<String, Object> body = body(List.of(item(beerAndTapa, 1, sel(groupBeer, beerA))));
            List<MockHttpServletResponse> replies = race(
                    () -> call("admin", post(ORDERS), body, null),
                    () -> call("camila", post(ORDERS), body, null));
            assertThat(replies.stream().map(MockHttpServletResponse::getStatus).sorted().toList())
                    .as("ronda %d", round).containsExactly(201, 422);
            assertThat(count("SELECT min(quantity_available) FROM stock_lot")).isGreaterThanOrEqualTo(0);
        }
        assertThat(count("SELECT count(*) FROM customer_order")).isEqualTo(6);
        assertThat(count("SELECT sum(quantity_available) FROM stock_lot WHERE product_id = " + beerA)).isZero();
        assertThat(count("SELECT sum(quantity) FROM stock_movement WHERE product_id = " + beerA)).isZero();
        // Σ lotes = Σ movimientos para el insumo compartido por la tapa (queso: 110 - 6 × 2)
        assertThat(count("SELECT sum(quantity_available) FROM stock_lot WHERE product_id = " + cheese))
                .isEqualTo(98);
        assertThat(count("SELECT sum(quantity) FROM stock_movement WHERE product_id = " + cheese)).isEqualTo(98);
        assertThat(count("SELECT count(*) FROM order_item_selection")).isEqualTo(6);
    }

    // ---------- regresión ----------

    @Test
    @DisplayName("Un combo sin composición (como los de la carta) se vende igual que antes: sin movimientos ni selecciones")
    void comboWithoutCompositionSellsAsBefore() throws Exception {
        long legacy = product("Combo de la carta", null, false, true);
        JsonNode order = createOrder(item(legacy, 2, null));
        assertThat(order.get("items").get(0).get("selections").size()).isZero();
        assertThat(count("SELECT count(*) FROM stock_movement WHERE type = 'SALE'")).isZero();
        assertThat(count("SELECT count(*) FROM order_item_lot")).isZero();
        assertThat(count("SELECT count(*) FROM order_item_selection")).isZero();
        // y con selecciones vacías explícitas
        as("admin", post(ORDERS), body(List.of(Map.of("productId", legacy, "quantity", 1, "selections", List.of()))))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("Migración V22: order_item_selection existe con su restricción única (ítem, grupo)")
    void migrationV22() {
        assertThat(count("SELECT count(*) FROM information_schema.columns WHERE table_name = 'order_item_selection' "
                + "AND column_name IN ('order_item_id','group_name','option_product_id','option_name','sort_order')"))
                .isEqualTo(5);
        assertThat(count("SELECT count(*) FROM information_schema.table_constraints WHERE table_name = "
                + "'order_item_selection' AND constraint_name = 'uq_order_item_selection'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM flyway_schema_history WHERE version = '22' AND success")).isEqualTo(1);
    }

    // ---------- apoyo ----------

    private void rejected(Map<String, Object> item) throws Exception {
        as("admin", post(ORDERS), body(List.of(item))).andExpect(status().isUnprocessableContent());
    }

    private void assertNothingSaved() {
        assertThat(count("SELECT count(*) FROM customer_order")).isZero();
        assertThat(count("SELECT count(*) FROM order_item")).isZero();
        assertThat(count("SELECT count(*) FROM order_item_selection")).isZero();
        assertThat(count("SELECT count(*) FROM order_item_lot")).isZero();
        assertThat(count("SELECT count(*) FROM stock_movement WHERE type = 'SALE'")).isZero();
    }

    @SafeVarargs
    private JsonNode createOrder(Map<String, Object>... items) throws Exception {
        String response = as("admin", post(ORDERS), body(List.of(items))).andExpect(status().isCreated()).andReturn()
                .getResponse().getContentAsString();
        return json.readTree(response);
    }

    private Map<String, Object> body(List<Map<String, Object>> items) {
        Map<String, Object> body = new HashMap<>();
        body.put("tableId", table);
        body.put("waiterId", lauraId);
        body.put("items", items);
        return body;
    }

    @SafeVarargs
    private static Map<String, Object> item(long productId, int quantity, Map<String, Object> first,
            Map<String, Object>... more) {
        Map<String, Object> item = new HashMap<>();
        item.put("productId", productId);
        item.put("quantity", quantity);
        if (first != null) {
            List<Map<String, Object>> selections = new ArrayList<>();
            selections.add(first);
            selections.addAll(List.of(more));
            item.put("selections", selections);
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

    private static Map<String, Object> optInactive(long productId) {
        return Map.of("productId", productId, "active", false);
    }

    @SafeVarargs
    private static Map<String, Object> group(String name, Map<String, Object>... options) {
        return Map.of("name", name, "options", new ArrayList<>(List.of(options)));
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

    private long totalOf(long productId) {
        return count("SELECT coalesce(sum(quantity_available), 0) FROM stock_lot WHERE product_id = " + productId);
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

    private MockHttpServletResponse call(String user, MockHttpServletRequestBuilder request, Object body, String key)
            throws Exception {
        request.header("Authorization", "Bearer " + tokens.get(user));
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return mockMvc.perform(request).andReturn().getResponse();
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
