package co.lacava.gestion.inventory.api;

/**
 * Salida manual (LCV-HU-05, D58). {@code outputTypeId}: tipo de salida activo (HU-25). Toda la validación (tipo,
 * observación, cantidad frente a la vigente) la hace {@code InventoryService} para responder los errores juntos.
 */
record RegisterOutputRequest(Long productId, Integer quantity, Long outputTypeId, String note) {
}
