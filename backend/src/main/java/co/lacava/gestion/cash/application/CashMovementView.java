package co.lacava.gestion.cash.application;

import java.math.BigDecimal;
import java.time.Instant;

import co.lacava.gestion.cash.domain.CashMovement;
import co.lacava.gestion.cash.domain.CashMovementType;

/** Movimiento manual de caja para la API. Se arma dentro de la transacción (usuario perezoso). */
public record CashMovementView(Long id, CashMovementType type, String typeLabel, BigDecimal amount, String reason,
        String userName, Instant createdAt) {

    public static CashMovementView from(CashMovement movement) {
        return new CashMovementView(movement.getId(), movement.getType(), movement.getType().getLabel(),
                movement.getAmount(), movement.getReason(), movement.getUser().getFullName(),
                movement.getCreatedAt());
    }
}
