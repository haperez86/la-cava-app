package co.lacava.gestion.orders.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;

/** Huella canónica de los ítems para Idempotency-Key (P7): compatible con el formato anterior y estable. */
class OrderCanonicalItemsTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private String canonical(List<CreateOrderRequest.ItemRequest> items) {
        return mapper.writeValueAsString(OrderController.canonicalItems(items));
    }

    @Test
    @DisplayName("Un ítem sin selecciones (ausentes o vacías) se serializa byte a byte como antes: productId, quantity, note")
    void itemWithoutSelectionsKeepsLegacyFormat() {
        String legacy = "[{\"productId\":5,\"quantity\":2,\"note\":\"sin hielo\"},"
                + "{\"productId\":6,\"quantity\":1,\"note\":null}]";
        assertThat(canonical(List.of(new CreateOrderRequest.ItemRequest(5L, 2, "sin hielo", null),
                new CreateOrderRequest.ItemRequest(6L, 1, null, null)))).isEqualTo(legacy);
        assertThat(canonical(List.of(new CreateOrderRequest.ItemRequest(5L, 2, "sin hielo", List.of()),
                new CreateOrderRequest.ItemRequest(6L, 1, null, List.of())))).isEqualTo(legacy);
        assertThat(canonical(null)).isEqualTo("null");
        assertThat(canonical(java.util.Arrays.asList((CreateOrderRequest.ItemRequest) null))).isEqualTo("[null]");
    }

    @Test
    @DisplayName("Las mismas selecciones en distinto orden dan la misma huella; otra selección, otra huella")
    void selectionsOrderDoesNotChangeTheFingerprint() {
        var a = new CreateOrderRequest.SelectionRequest(1L, 10L);
        var b = new CreateOrderRequest.SelectionRequest(2L, 20L);
        var c = new CreateOrderRequest.SelectionRequest(2L, 21L);
        String first = canonical(List.of(new CreateOrderRequest.ItemRequest(7L, 1, null, List.of(a, b))));
        String reversed = canonical(List.of(new CreateOrderRequest.ItemRequest(7L, 1, null, List.of(b, a))));
        String other = canonical(List.of(new CreateOrderRequest.ItemRequest(7L, 1, null, List.of(a, c))));

        assertThat(reversed).isEqualTo(first);
        assertThat(other).isNotEqualTo(first);
        assertThat(first).isEqualTo("[{\"productId\":7,\"quantity\":1,\"note\":null,\"selections\":"
                + "[{\"groupId\":1,\"productId\":10},{\"groupId\":2,\"productId\":20}]}]");
    }
}
