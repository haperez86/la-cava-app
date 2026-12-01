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
 *
 * <p>S16: {@code observations} del arqueo; {@code countStale} indica que, después de guardar el conteo, cambió lo
 * esperado ({@code staleChanges} dice qué); {@code openAccounts} son las cuentas aún sin cobrar (solo con el turno
 * abierto) y {@code closedWithOpenAccounts} las que había al cerrar con confirmación ({@code null} si no había o el
 * turno es anterior a V16).
 */
public record CashSessionView(Long id, CashSessionStatus status, BigDecimal openingAmount, Instant openedAt,
        String openedByName, Instant closedAt, String closedByName, BigDecimal cashSales, BigDecimal cashIn,
        BigDecimal cashOut, BigDecimal expectedCash, BigDecimal countedCash, BigDecimal difference,
        CashResult result, List<CashCountView> counts, List<CashMovementView> movements,
        List<Reconciliation> reconciliations, String observations, Instant countSavedAt, boolean countStale,
        List<StaleChange> staleChanges, OpenAccountsSummary openAccounts,
        OpenAccountsSummary closedWithOpenAccounts) {

    /**
     * Conciliación de un balde (medio + marca histórica, S14; {@code legacy} solo es true para las transferencias
     * anteriores a la migración V15): esperado (facturas del turno), reportado ({@code null} = pendiente), diferencia
     * (reportado - esperado, {@code null} si está pendiente) y estado. Un medio sin facturas cuenta como 0 reportado.
     */
    public record Reconciliation(ReconciledMethod paymentMethod, boolean legacy, String label, BigDecimal expected,
            BigDecimal reported, BigDecimal difference, CashResult result, long billsCount) {
    }

    /**
     * Qué cambió desde que se guardó el conteo: {@code key} es CASH_SALES, CASH_IN, CASH_OUT o el medio (NEQUI,
     * DAVIPLATA, TRANSFER, CARD, TRANSFER_LEGACY); {@code before} y {@code now} son totales en pesos.
     */
    public record StaleChange(String key, String label, BigDecimal before, BigDecimal now) {
    }
}
