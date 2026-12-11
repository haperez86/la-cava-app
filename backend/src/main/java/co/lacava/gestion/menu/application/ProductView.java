package co.lacava.gestion.menu.application;

import java.math.BigDecimal;
import java.time.LocalDate;

import co.lacava.gestion.menu.domain.Product;

/** Producto con su existencia vigente, listo para la API (los controllers no exponen entidades). */
public record ProductView(
        Long id,
        String name,
        Long categoryId,
        String categoryName,
        BigDecimal price,
        String description,
        String icon,
        int minStock,
        String controlUnit,
        String purchasePresentation,
        BigDecimal purchaseCost,
        String supplier,
        boolean active,
        boolean sellable,
        boolean tracksStock,
        String portionKind,
        Integer portionsPerPresentation,
        String seasonName,
        LocalDate seasonUntil,
        int available,
        ProductState state,
        boolean orderable,
        String blockReason,
        boolean comboConfigured,
        boolean isCombo,
        boolean requiresRecipe) {

    static ProductView of(Product product, int available, LocalDate today) {
        return of(product, available, today, false);
    }

    static ProductView of(Product product, int available, LocalDate today, boolean comboConfigured) {
        // Sin control de existencias el producto se trata como con existencia ilimitada: la existencia no influye.
        ProductState state = product.isSellable()
                ? ProductState.of(product.isActive(), product.getSeasonUntil(), today,
                        product.isTracksStock() ? available : 1)
                : ProductState.NOT_SOLD;
        return new ProductView(product.getId(), product.getName(), product.getCategory().getId(),
                product.getCategory().getName(), product.getPrice(), product.getDescription(), product.getIcon(),
                product.getMinStock(), product.getControlUnit(), product.getPurchasePresentation(),
                product.getPurchaseCost(), product.getSupplier(), product.isActive(), product.isSellable(),
                product.isTracksStock(), product.getPortionKind(), product.getPortionsPerPresentation(),
                product.getSeasonName(),
                product.getSeasonUntil(), product.isTracksStock() ? available : 0, state, state.orderable(), state.blockReason(),
                comboConfigured, co.lacava.gestion.menu.domain.ComboCategory.isCombo(product), product.isRequiresRecipe());
    }

    /** Compatibility constructor for existing internal tests and seed fixtures. */
    public ProductView(Long id, String name, Long categoryId, String categoryName, BigDecimal price,
            String description, String icon, int minStock, boolean active, String seasonName,
            LocalDate seasonUntil, int available, ProductState state, boolean orderable, String blockReason) {
        this(id, name, categoryId, categoryName, price, description, icon, minStock, "UNIDAD", null, null, null,
                active, true, true, null, null, seasonName, seasonUntil, available, state, orderable, blockReason, false,
                co.lacava.gestion.menu.domain.ComboCategory.matches(categoryName), false);
    }
}
