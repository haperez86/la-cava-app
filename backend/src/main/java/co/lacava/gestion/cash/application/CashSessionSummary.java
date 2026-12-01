package co.lacava.gestion.cash.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import co.lacava.gestion.cash.domain.CashResult;
import co.lacava.gestion.cash.domain.CashSessionStatus;
import co.lacava.gestion.cash.domain.ReconciledMethod;

/**
 * Resumen de un turno para el historial (S16): quién y cuándo abrió y cerró, base, efectivo esperado, contado,
 * diferencia, observaciones, cuentas abiertas al cerrar y total facturado por medio. En un turno abierto el esperado es
 * el vigente y contado/diferencia solo existen si ya hay conteo; en los anteriores a V16 lo nuevo es {@code null}.
 */
public record CashSessionSummary(Long id, CashSessionStatus status, Instant openedAt, String openedByName,
        Instant closedAt, String closedByName, BigDecimal openingAmount, BigDecimal expectedCash,
        BigDecimal countedCash, BigDecimal difference, CashResult result, String observations,
        OpenAccountsSummary closedWithOpenAccounts, List<MethodTotal> totalsByMethod) {

    /** Facturado en el turno por medio ({@code legacy}: transferencias históricas sin especificar). */
    public record MethodTotal(String paymentMethod, boolean legacy, String label, BigDecimal total, long billsCount) {

        public static MethodTotal of(String paymentMethod, boolean legacy, BigDecimal total, long billsCount) {
            String label;
            if ("CASH".equals(paymentMethod)) {
                label = "Efectivo";
            } else if (legacy) {
                label = co.lacava.gestion.cash.domain.ReconciliationBucket.LEGACY_TRANSFER_LABEL;
            } else {
                label = ReconciledMethod.valueOf(paymentMethod).getLabel();
            }
            return new MethodTotal(paymentMethod, legacy, label, total, billsCount);
        }
    }
}
