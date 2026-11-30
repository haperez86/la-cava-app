package co.lacava.gestion.inventory.api;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

record InventoryAdjustmentRequest(
        @NotNull(message = "El producto es obligatorio.") Long productId,
        @NotNull(message = "El conteo físico es obligatorio.")
        @PositiveOrZero(message = "El conteo físico no puede ser negativo.") Integer countedStock,
        @NotBlank(message = "El motivo es obligatorio.")
        @Size(max = 140, message = "El motivo admite máximo 140 caracteres.") String reason,
        LocalDate expiresOn) {
}
