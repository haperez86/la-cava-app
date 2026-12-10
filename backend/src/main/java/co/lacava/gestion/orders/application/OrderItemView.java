package co.lacava.gestion.orders.application;

import java.math.BigDecimal;
import java.util.List;

import co.lacava.gestion.orders.domain.OrderItem;
import co.lacava.gestion.orders.domain.OrderItemSelection;

/**
 * Ítem de un pedido con su subtotal ({@code unitPrice × quantity}) y, si es un combo con grupos de opciones, lo que
 * eligió el cliente (nombres tal como estaban al pedir; lista vacía si no hay).
 */
public record OrderItemView(Long id, Long productId, String productName, BigDecimal unitPrice, int quantity,
        String note, BigDecimal subtotal, List<SelectionView> selections) {

    /** Opción elegida en un grupo del combo. */
    public record SelectionView(String groupName, Long productId, String productName) {

        static SelectionView of(OrderItemSelection selection) {
            return new SelectionView(selection.getGroupName(), selection.getOptionProductId(),
                    selection.getOptionName());
        }
    }

    public static OrderItemView of(OrderItem item) {
        return of(item, List.of());
    }

    public static OrderItemView of(OrderItem item, List<OrderItemSelection> selections) {
        return new OrderItemView(item.getId(), item.getProductId(), item.getProductName(), item.getUnitPrice(),
                item.getQuantity(), item.getNote(), item.subtotal(),
                selections.stream().map(SelectionView::of).toList());
    }
}
