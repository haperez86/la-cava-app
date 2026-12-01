package co.lacava.gestion.reports.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import co.lacava.gestion.billing.domain.PaymentMethod;
import co.lacava.gestion.reports.infrastructure.ReportQueries;
import co.lacava.gestion.reports.infrastructure.ReportQueries.AmountCount;
import co.lacava.gestion.reports.infrastructure.ReportQueries.PaymentTotal;

/**
 * Informe mensual o de rango libre (LCV-HU-20, D49), adaptado del {@code SalesReportService} de Proto: todas las
 * cifras salen de consultas agregadas en {@link ReportQueries}; aquí solo se resuelve el periodo con el
 * {@link Clock} en la zona de negocio (D16) y se arma la respuesta.
 */
@Service
public class MonthlyReportService {

    /** Productos del ranking. */
    public static final int TOP_LIMIT = 10;

    private final ReportQueries queries;
    private final Clock clock;
    private final ZoneId businessZone;

    public MonthlyReportService(ReportQueries queries, Clock clock, ZoneId businessZone) {
        this.queries = queries;
        this.clock = clock;
        this.businessZone = businessZone;
    }

    public ReportPeriod period(String month, LocalDate from, LocalDate to) {
        return ReportPeriod.of(month, from, to, LocalDate.ofInstant(clock.instant(), businessZone), businessZone);
    }

    @Transactional(readOnly = true)
    public MonthlyReportView report(String month, LocalDate from, LocalDate to) {
        return report(period(month, from, to));
    }

    @Transactional(readOnly = true)
    public MonthlyReportView report(ReportPeriod period) {
        AmountCount orders = queries.ordersBetween(period.start(), period.end());
        AmountCount open = queries.openOrdersBetween(period.start(), period.end());
        AmountCount collected = queries.billsBetween(period.start(), period.end());
        List<MonthlyReportView.TopProduct> top = queries.topProducts(period.start(), period.end(), TOP_LIMIT).stream()
                .map(p -> new MonthlyReportView.TopProduct(p.productId(), p.name(), p.units(), p.value())).toList();
        List<MonthlyReportView.BillRow> bills = queries.billsDetail(period.start(), period.end()).stream()
                .map(b -> new MonthlyReportView.BillRow(b.number(), b.createdAt(), b.tableNumber(), b.cashierName(),
                        b.paymentMethod(), b.legacyTransfer(), b.total(), b.accountLabel())).toList();
        return new MonthlyReportView(new MonthlyReportView.Period(period.month(), period.from(), period.to()),
                orders.count(), orders.amount(), collected.amount(), open.amount(), top,
                payments(queries.paymentTotals(period.start(), period.end())), bills);
    }

    /**
     * Los cinco medios de pago, en el orden del enum, con cero para los que no tuvieron facturas, y al final las
     * transferencias históricas si el periodo las tiene.
     */
    private static List<MonthlyReportView.PaymentSummary> payments(List<PaymentTotal> totals) {
        Map<PaymentMethod, PaymentTotal> byMethod = new EnumMap<>(PaymentMethod.class);
        PaymentTotal legacy = null;
        for (PaymentTotal t : totals) {
            if (t.legacyTransfer()) {
                legacy = t;
            } else {
                byMethod.put(t.paymentMethod(), t);
            }
        }
        List<MonthlyReportView.PaymentSummary> out = new ArrayList<>();
        for (PaymentMethod method : PaymentMethod.values()) {
            PaymentTotal t = byMethod.get(method);
            out.add(new MonthlyReportView.PaymentSummary(method, false, t == null ? 0 : t.bills(),
                    t == null ? BigDecimal.ZERO : t.total()));
        }
        if (legacy != null) {
            out.add(new MonthlyReportView.PaymentSummary(PaymentMethod.TRANSFER, true, legacy.bills(),
                    legacy.total()));
        }
        return out;
    }
}
