package co.lacava.gestion.inventory.application;

/** Resultado de conteo físico, con diferencia con signo y existencias agregadas antes/después. */
public record AdjustmentView(Long productId, int countedStock, int delta, int previousStock, int newStock) {
}
