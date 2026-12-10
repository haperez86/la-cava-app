package co.lacava.gestion.menu.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Componente fijo de un combo: el combo incluye {@code quantity} unidades del producto {@code componentId}. */
@Entity
@Table(name = "combo_component")
public class ComboComponent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "combo_id", nullable = false, updatable = false)
    private Long comboId;

    @Column(name = "component_id", nullable = false, updatable = false)
    private Long componentId;

    @Column(nullable = false, updatable = false)
    private int quantity;

    @Column(name = "sort_order", nullable = false, updatable = false)
    private int sortOrder;

    protected ComboComponent() {
    }

    public ComboComponent(Long comboId, Long componentId, int quantity, int sortOrder) {
        this.comboId = comboId;
        this.componentId = componentId;
        this.quantity = quantity;
        this.sortOrder = sortOrder;
    }

    public Long getId() {
        return id;
    }

    public Long getComboId() {
        return comboId;
    }

    public Long getComponentId() {
        return componentId;
    }

    public int getQuantity() {
        return quantity;
    }

    public int getSortOrder() {
        return sortOrder;
    }
}
