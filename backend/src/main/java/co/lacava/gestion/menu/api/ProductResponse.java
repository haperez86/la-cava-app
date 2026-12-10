package co.lacava.gestion.menu.api;

import java.math.BigDecimal;
import java.time.LocalDate;

import co.lacava.gestion.menu.application.ProductState;
import co.lacava.gestion.menu.application.ProductView;

/**
 * Producto en la API. {@code available} es la existencia vigente (lotes con vencimiento {@code >= hoy}).
 * {@code state} (INACTIVE, OUT_OF_SEASON, OUT_OF_STOCK, ON_MENU), {@code orderable} y {@code blockReason}
 * (nulo si es pedible) se calculan con el reloj de negocio.
 */
public record ProductResponse(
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

    static ProductResponse from(ProductView view) {
        return new ProductResponse(view.id(), view.name(), view.categoryId(), view.categoryName(), view.price(),
                view.description(), view.icon(), view.minStock(), view.controlUnit(), view.purchasePresentation(),
                view.purchaseCost(), view.supplier(), view.active(), view.sellable(), view.tracksStock(),
                view.portionKind(), view.portionsPerPresentation(), view.seasonName(), view.seasonUntil(),
                view.available(), view.state(), view.orderable(), view.blockReason(),
                view.comboConfigured(), view.isCombo(), view.requiresRecipe());
    }
}
