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
        String seasonName,
        LocalDate seasonUntil,
        int available,
        ProductState state,
        boolean orderable,
        String blockReason) {

    static ProductView of(Product product, int available, LocalDate today) {
        ProductState state = ProductState.of(product.isActive(), product.getSeasonUntil(), today, available);
        return new ProductView(product.getId(), product.getName(), product.getCategory().getId(),
                product.getCategory().getName(), product.getPrice(), product.getDescription(), product.getIcon(),
                product.getMinStock(), product.getControlUnit(), product.getPurchasePresentation(),
                product.getPurchaseCost(), product.getSupplier(), product.isActive(), product.getSeasonName(),
                product.getSeasonUntil(), available, state, state.orderable(), state.blockReason());
    }

    /** Compatibility constructor for existing internal tests and seed fixtures. */
    public ProductView(Long id, String name, Long categoryId, String categoryName, BigDecimal price,
            String description, String icon, int minStock, boolean active, String seasonName,
            LocalDate seasonUntil, int available, ProductState state, boolean orderable, String blockReason) {
        this(id, name, categoryId, categoryName, price, description, icon, minStock, "UNIDAD", null, null, null,
                active, seasonName, seasonUntil, available, state, orderable, blockReason);
    }
}
