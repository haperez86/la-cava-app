package co.lacava.gestion.menu.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** Producto vendible de la carta, con temporada opcional (nombre y fecha "disponible hasta"). */
@Entity
@Table(name = "product")
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 60)
    private String name;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal price;

    @Column(length = 120)
    private String description;

    @Column(length = 16)
    private String icon;

    @Column(name = "min_stock", nullable = false)
    private int minStock;

    @Column(name = "control_unit", nullable = false, length = 30)
    private String controlUnit = "UNIDAD";

    @Column(name = "purchase_presentation", length = 80)
    private String purchasePresentation;

    @Column(name = "purchase_cost", precision = 14, scale = 2)
    private BigDecimal purchaseCost;

    @Column(length = 80)
    private String supplier;

    @Column(nullable = false)
    private boolean active = true;

    /** Si se vende en el Menu; los insumos (false) solo se controlan en Inventario. */
    @Column(nullable = false)
    private boolean sellable = true;

    /** Si Inventario controla su existencia; los combos y productos sin stock (false) se venden sin lotes. */
    @Column(name = "tracks_stock", nullable = false)
    private boolean tracksStock = true;

    /** PORTION o SHOT: el stock se cuenta en porciones o shots enteros (P8); nulo = comportamiento habitual. */
    @Column(name = "portion_kind", length = 10)
    private String portionKind;

    /** Porciones o shots que salen de cada presentación de compra; presente si y solo si hay {@code portionKind}. */
    @Column(name = "portions_per_presentation")
    private Integer portionsPerPresentation;

    /** Marca explícita (D83): no se vende sin al menos una línea de receta. Solo con {@code tracksStock = false}. */
    @Column(name = "requires_recipe", nullable = false)
    private boolean requiresRecipe;

    @Column(name = "season_name", length = 40)
    private String seasonName;

    @Column(name = "season_until")
    private LocalDate seasonUntil;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Product() {
    }

    public Product(Instant createdAt) {
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    /** Reemplaza los datos editables del producto. */
    public void update(String name, Category category, BigDecimal price, String description, String icon,
            int minStock, String controlUnit, String purchasePresentation, BigDecimal purchaseCost, String supplier,
            String seasonName, LocalDate seasonUntil, boolean sellable, boolean tracksStock,
            String portionKind, Integer portionsPerPresentation, boolean requiresRecipe, Instant now) {
        this.requiresRecipe = requiresRecipe;
        this.portionKind = portionKind;
        this.portionsPerPresentation = portionsPerPresentation;
        this.sellable = sellable;
        this.tracksStock = tracksStock;
        this.name = name;
        this.category = category;
        this.price = price;
        this.description = description;
        this.icon = icon;
        this.minStock = minStock;
        this.controlUnit = controlUnit;
        this.purchasePresentation = purchasePresentation;
        this.purchaseCost = purchaseCost;
        this.supplier = supplier;
        this.seasonName = seasonName;
        this.seasonUntil = seasonUntil;
        this.updatedAt = now;
    }

    public void setActive(boolean active, Instant now) {
        this.active = active;
        this.updatedAt = now;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public Category getCategory() {
        return category;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public String getDescription() {
        return description;
    }

    public String getIcon() {
        return icon;
    }

    public int getMinStock() {
        return minStock;
    }

    public String getControlUnit() {
        return controlUnit;
    }

    public String getPurchasePresentation() {
        return purchasePresentation;
    }

    public BigDecimal getPurchaseCost() {
        return purchaseCost;
    }

    public String getSupplier() {
        return supplier;
    }

    public boolean isActive() {
        return active;
    }

    public boolean isSellable() {
        return sellable;
    }

    public boolean isTracksStock() {
        return tracksStock;
    }

    public boolean isRequiresRecipe() {
        return requiresRecipe;
    }

    public String getPortionKind() {
        return portionKind;
    }

    public Integer getPortionsPerPresentation() {
        return portionsPerPresentation;
    }

    public String getSeasonName() {
        return seasonName;
    }

    public LocalDate getSeasonUntil() {
        return seasonUntil;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
