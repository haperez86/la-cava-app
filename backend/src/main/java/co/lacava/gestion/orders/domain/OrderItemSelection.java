package co.lacava.gestion.orders.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Opción elegida en una línea de combo (P7). Guarda los nombres del grupo y de la opción como estaban al pedir, para
 * que el detalle y la comanda no cambien si luego se renombra el producto o se edita el combo.
 */
@Entity
@Table(name = "order_item_selection")
public class OrderItemSelection {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_item_id", nullable = false, updatable = false)
    private Long orderItemId;

    @Column(name = "group_name", nullable = false, length = 60, updatable = false)
    private String groupName;

    @Column(name = "option_product_id", nullable = false, updatable = false)
    private Long optionProductId;

    @Column(name = "option_name", nullable = false, length = 120, updatable = false)
    private String optionName;

    @Column(name = "sort_order", nullable = false, updatable = false)
    private int sortOrder;

    protected OrderItemSelection() {
    }

    public OrderItemSelection(Long orderItemId, String groupName, Long optionProductId, String optionName,
            int sortOrder) {
        this.orderItemId = orderItemId;
        this.groupName = groupName;
        this.optionProductId = optionProductId;
        this.optionName = optionName;
        this.sortOrder = sortOrder;
    }

    public Long getId() {
        return id;
    }

    public Long getOrderItemId() {
        return orderItemId;
    }

    public String getGroupName() {
        return groupName;
    }

    public Long getOptionProductId() {
        return optionProductId;
    }

    public String getOptionName() {
        return optionName;
    }

    public int getSortOrder() {
        return sortOrder;
    }
}
