package co.lacava.gestion.reports.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import co.lacava.gestion.billing.domain.PaymentMethod;

/** Informe del periodo (LCV-HU-20, D49). Los montos son {@link BigDecimal}; los instantes, ISO-8601 en UTC. */
public record MonthlyReportView(Period period, long orders, BigDecimal consumption, BigDecimal collected,
        BigDecimal receivable, List<TopProduct> topProducts, List<PaymentSummary> paymentMethods,
        List<BillRow> bills) {

    /** {@code month} es AAAA-MM si el periodo es un mes completo y null si es un rango libre. */
    public record Period(String month, LocalDate from, LocalDate to) {
    }

    public record TopProduct(long productId, String name, long units, BigDecimal value) {
    }

    /**
     * Facturas del periodo con ese medio de pago (siempre vienen los cinco medios, aunque estén en cero). Las
     * {@code TRANSFER} anteriores a la migración V15 vienen aparte con {@code legacyTransfer = true}, solo si el
     * periodo las tiene (S14).
     */
    public record PaymentSummary(PaymentMethod paymentMethod, boolean legacyTransfer, long bills, BigDecimal total) {
    }

    public record BillRow(String number, Instant createdAt, int tableNumber, String cashierName,
            PaymentMethod paymentMethod, boolean legacyTransfer, BigDecimal total, String accountLabel) {
    }
}
