package co.lacava.gestion.menu.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Grupo de opciones seleccionables de un combo (p. ej. «Elige tu bebida»). */
@Entity
@Table(name = "combo_option_group")
public class ComboOptionGroup {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "combo_id", nullable = false, updatable = false)
    private Long comboId;

    @Column(nullable = false, updatable = false, length = 60)
    private String name;

    @Column(name = "sort_order", nullable = false, updatable = false)
    private int sortOrder;

    protected ComboOptionGroup() {
    }

    public ComboOptionGroup(Long comboId, String name, int sortOrder) {
        this.comboId = comboId;
        this.name = name;
        this.sortOrder = sortOrder;
    }

    public Long getId() {
        return id;
    }

    public Long getComboId() {
        return comboId;
    }

    public String getName() {
        return name;
    }

    public int getSortOrder() {
        return sortOrder;
    }
}
