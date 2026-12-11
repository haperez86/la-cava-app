package co.lacava.gestion.menu.application;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Datos editables de un producto (alta y edición). Los límites de longitud y rangos los valida la API con Bean
 * Validation; {@link ProductService} valida las reglas entre campos (CA2) y normaliza espacios.
 */
public record ProductData(
        String name,
        Long categoryId,
        BigDecimal price,
        String description,
        String icon,
        Integer minStock,
        String controlUnit,
        String purchasePresentation,
        BigDecimal purchaseCost,
        String supplier,
        String seasonName,
        LocalDate seasonUntil,
        Boolean sellable,
        Boolean tracksStock,
        String portionKind,
        Integer portionsPerPresentation,
        Boolean requiresRecipe) {

    /** Sin marca requiresRecipe (nula): en alta queda false; en edicion conserva el valor actual. */
    public ProductData(String name, Long categoryId, BigDecimal price, String description, String icon,
            Integer minStock, String controlUnit, String purchasePresentation, BigDecimal purchaseCost,
            String supplier, String seasonName, LocalDate seasonUntil, Boolean sellable, Boolean tracksStock,
            String portionKind, Integer portionsPerPresentation) {
        this(name, categoryId, price, description, icon, minStock, controlUnit, purchasePresentation, purchaseCost,
                supplier, seasonName, seasonUntil, sellable, tracksStock, portionKind, portionsPerPresentation, null);
    }

    /** Sin porciones ni shots: el producto se cuenta como hasta ahora (P8). */
    public ProductData(String name, Long categoryId, BigDecimal price, String description, String icon,
            Integer minStock, String controlUnit, String purchasePresentation, BigDecimal purchaseCost,
            String supplier, String seasonName, LocalDate seasonUntil, Boolean sellable, Boolean tracksStock) {
        this(name, categoryId, price, description, icon, minStock, controlUnit, purchasePresentation, purchaseCost,
                supplier, seasonName, seasonUntil, sellable, tracksStock, null, null);
    }

    /** Sin bandera tracksStock (nula): en alta controla existencias; en edicion conserva el valor actual. */
    public ProductData(String name, Long categoryId, BigDecimal price, String description, String icon,
            Integer minStock, String controlUnit, String purchasePresentation, BigDecimal purchaseCost,
            String supplier, String seasonName, LocalDate seasonUntil, Boolean sellable) {
        this(name, categoryId, price, description, icon, minStock, controlUnit, purchasePresentation, purchaseCost,
                supplier, seasonName, seasonUntil, sellable, null);
    }

    /** Sin bandera sellable (nulo): en alta queda vendible; en edicion conserva el valor actual. */
    public ProductData(String name, Long categoryId, BigDecimal price, String description, String icon,
            Integer minStock, String controlUnit, String purchasePresentation, BigDecimal purchaseCost,
            String supplier, String seasonName, LocalDate seasonUntil) {
        this(name, categoryId, price, description, icon, minStock, controlUnit, purchasePresentation, purchaseCost,
                supplier, seasonName, seasonUntil, null);
    }

    /** Compatibility constructor for existing internal callers and seed data. */
    public ProductData(String name, Long categoryId, BigDecimal price, String description, String icon,
            Integer minStock, String seasonName, LocalDate seasonUntil) {
        this(name, categoryId, price, description, icon, minStock, null, null, null, null, seasonName,
                seasonUntil);
    }
}
