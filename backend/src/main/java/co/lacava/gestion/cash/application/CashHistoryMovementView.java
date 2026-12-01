package co.lacava.gestion.cash.application;

import java.math.BigDecimal;
import java.time.Instant;

import co.lacava.gestion.cash.domain.CashMovement;
import co.lacava.gestion.cash.domain.CashMovementType;

/** Movimiento de caja del historial (todos los turnos). Solo lectura: los movimientos son inmutables. */
public record CashHistoryMovementView(Long id, Long sessionId, CashMovementType type, String typeLabel,
        BigDecimal amount, String reason, String userName, Instant createdAt) {

    public static CashHistoryMovementView from(CashMovement movement) {
        return new CashHistoryMovementView(movement.getId(), movement.getSession().getId(), movement.getType(),
                movement.getType().getLabel(), movement.getAmount(), movement.getReason(),
                movement.getUser().getFullName(), movement.getCreatedAt());
    }
}
