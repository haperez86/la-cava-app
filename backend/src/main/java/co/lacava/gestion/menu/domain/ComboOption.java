package co.lacava.gestion.menu.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Opción de un grupo de un combo: el producto {@code productId}, activa o no. */
@Entity
@Table(name = "combo_option")
public class ComboOption {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "group_id", nullable = false, updatable = false)
    private Long groupId;

    @Column(name = "product_id", nullable = false, updatable = false)
    private Long productId;

    @Column(nullable = false, updatable = false)
    private boolean active;

    @Column(name = "sort_order", nullable = false, updatable = false)
    private int sortOrder;

    protected ComboOption() {
    }

    public ComboOption(Long groupId, Long productId, boolean active, int sortOrder) {
        this.groupId = groupId;
        this.productId = productId;
        this.active = active;
        this.sortOrder = sortOrder;
    }

    public Long getId() {
        return id;
    }

    public Long getGroupId() {
        return groupId;
    }

    public Long getProductId() {
        return productId;
    }

    public boolean isActive() {
        return active;
    }

    public int getSortOrder() {
        return sortOrder;
    }
}
