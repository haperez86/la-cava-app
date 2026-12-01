package co.lacava.gestion.inventory.api;

import co.lacava.gestion.inventory.application.AdjustmentView;

record InventoryAdjustmentResponse(Long productId, int countedStock, int delta, int previousStock, int newStock) {

    static InventoryAdjustmentResponse from(AdjustmentView view) {
        return new InventoryAdjustmentResponse(view.productId(), view.countedStock(), view.delta(),
                view.previousStock(), view.newStock());
    }
}
