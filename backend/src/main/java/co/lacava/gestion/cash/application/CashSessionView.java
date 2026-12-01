package co.lacava.gestion.cash.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import co.lacava.gestion.cash.domain.CashResult;
import co.lacava.gestion.cash.domain.CashSessionStatus;
import co.lacava.gestion.cash.domain.ReconciledMethod;

/**
 * Turno de caja con su resumen (docs/01 §7): base, facturas en efectivo del turno, entradas, salidas y efectivo
 * esperado, más la conciliación de datáfono y transferencias (D55). {@code countedCash}, {@code difference} y
 * {@code result} son {@code null} mientras no haya conteo.
 */
public record CashSessionView(Long id, CashSessionStatus status, BigDecimal openingAmount, Instant openedAt,
        String openedByName, Instant closedAt, String closedByName, BigDecimal cashSales, BigDecimal cashIn,
        BigDecimal cashOut, BigDecimal expectedCash, BigDecimal countedCash, BigDecimal difference,
        CashResult result, List<CashCountView> counts, List<CashMovementView> movements,
        List<Reconciliation> reconciliations) {

    /**
     * Conciliación de un balde (medio + marca histórica, S14; {@code legacy} solo es true para las transferencias
     * anteriores a la migración V15): esperado (facturas del turno), reportado ({@code null} = pendiente), diferencia
     * (reportado - esperado, {@code null} si está pendiente) y estado. Un medio sin facturas cuenta como 0 reportado.
     */
    public record Reconciliation(ReconciledMethod paymentMethod, boolean legacy, String label, BigDecimal expected,
            BigDecimal reported, BigDecimal difference, CashResult result, long billsCount) {
    }
}
