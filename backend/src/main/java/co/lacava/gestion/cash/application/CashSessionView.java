package co.lacava.gestion.cash.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import co.lacava.gestion.cash.domain.CashResult;
import co.lacava.gestion.cash.domain.CashSessionStatus;

/**
 * Turno de caja con su resumen (docs/01 §7): base, facturas en efectivo del turno, entradas, salidas y efectivo
 * esperado. {@code countedCash}, {@code difference} y {@code result} son {@code null} mientras no haya conteo.
 */
public record CashSessionView(Long id, CashSessionStatus status, BigDecimal openingAmount, Instant openedAt,
        String openedByName, Instant closedAt, String closedByName, BigDecimal cashSales, BigDecimal cashIn,
        BigDecimal cashOut, BigDecimal expectedCash, BigDecimal countedCash, BigDecimal difference,
        CashResult result, List<CashCountView> counts, List<CashMovementView> movements) {
}
