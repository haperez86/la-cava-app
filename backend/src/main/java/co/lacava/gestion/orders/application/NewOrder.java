package co.lacava.gestion.orders.application;

import java.util.List;

/**
 * Datos de un pedido nuevo tal como llegan ({@code POST /orders}); el servicio los valida. {@code tableCode} es el
 * comprobante de mesa (D37) y no se expone en {@code toString}.
 */
public record NewOrder(Long tableId, Long waiterId, List<Item> items, String note, String tableCode) {

    /** Opción elegida en un grupo de un combo (P7). */
    public record Selection(Long groupId, Long productId) {
    }

    /** {@code selections} opcional: una opción por cada grupo del combo; la misma para todas las unidades de la línea. */
    public record Item(Long productId, Integer quantity, String note, List<Selection> selections) {

        public Item(Long productId, Integer quantity, String note) {
            this(productId, quantity, note, null);
        }
    }

    @Override
    public String toString() {
        return "NewOrder[tableId=" + tableId + ", waiterId=" + waiterId + ", items=" + items + "]";
    }
}
