package co.lacava.gestion.menu.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Línea de receta: la preparación {@code productId} gasta {@code quantity} del insumo {@code ingredientId}. */
@Entity
@Table(name = "recipe_line")
public class RecipeLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "product_id", nullable = false, updatable = false)
    private Long productId;

    @Column(name = "ingredient_id", nullable = false, updatable = false)
    private Long ingredientId;

    @Column(nullable = false, updatable = false)
    private int quantity;

    protected RecipeLine() {
    }

    public RecipeLine(Long productId, Long ingredientId, int quantity) {
        this.productId = productId;
        this.ingredientId = ingredientId;
        this.quantity = quantity;
    }

    public Long getId() {
        return id;
    }

    public Long getProductId() {
        return productId;
    }

    public Long getIngredientId() {
        return ingredientId;
    }

    public int getQuantity() {
        return quantity;
    }
}
