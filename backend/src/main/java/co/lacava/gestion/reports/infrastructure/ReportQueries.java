package co.lacava.gestion.reports.infrastructure;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import co.lacava.gestion.billing.domain.PaymentMethod;
import co.lacava.gestion.shared.AccountLabels;

/**
 * Consultas agregadas de los informes (D48). Solo lectura y en SQL nativo: las sumas se hacen en la base y no se
 * cargan entidades. Los límites de fecha ya vienen en {@link Instant} (el servicio los calcula con el {@code Clock}
 * y la zona de negocio).
 */
@Repository
public class ReportQueries {

    private static final String OPEN = "('PENDING', 'IN_PREPARATION', 'READY', 'DELIVERED')";

    private final JdbcTemplate jdbc;

    public ReportQueries(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Total y cantidad de facturas creadas en {@code [from, to)}. */
    public AmountCount billsBetween(Instant from, Instant to) {
        return jdbc.queryForObject(
                "SELECT COALESCE(SUM(total), 0), COUNT(*) FROM bill WHERE created_at >= ? AND created_at < ?",
                (rs, i) -> new AmountCount(rs.getBigDecimal(1), rs.getLong(2)), Timestamp.from(from),
                Timestamp.from(to));
    }

    /** Pedidos en {@code PENDING}, {@code IN_PREPARATION} y {@code READY}, y cuántos están {@code READY}. */
    public ActiveOrders activeOrders() {
        return jdbc.queryForObject("""
                SELECT COUNT(*), COUNT(*) FILTER (WHERE status = 'READY')
                  FROM customer_order WHERE status IN ('PENDING', 'IN_PREPARATION', 'READY')
                """, (rs, i) -> new ActiveOrders(rs.getLong(1), rs.getLong(2)));
    }

    /** Mesas activas con algún pedido abierto (incluye {@code DELIVERED}) y total de mesas activas. */
    public TableOccupancy tableOccupancy() {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FILTER (WHERE EXISTS (SELECT 1 FROM customer_order o
                                                       WHERE o.table_id = t.id AND o.status IN %s)),
                       COUNT(*)
                  FROM dining_table t WHERE t.active AND t.kind = 'TABLE'
                """.formatted(OPEN), (rs, i) -> new TableOccupancy(rs.getLong(1), rs.getLong(2)));
    }

    /** Suma de los pedidos abiertos ({@code unit_price × quantity}) y cuántas mesas distintas los tienen. */
    public AmountCount receivable() {
        return jdbc.queryForObject("""
                SELECT COALESCE((SELECT SUM(i.unit_price * i.quantity)
                                   FROM order_item i JOIN customer_order o ON o.id = i.order_id
                                  WHERE o.status IN %s), 0),
                       (SELECT COUNT(DISTINCT o.table_id) FROM customer_order o WHERE o.status IN %s)
                """.formatted(OPEN, OPEN), (rs, i) -> new AmountCount(rs.getBigDecimal(1), rs.getLong(2)));
    }

    /**
     * Producto con más unidades en las líneas de las facturas de {@code [from, to)}; empate: mayor valor y luego
     * nombre.
     */
    public Optional<TopProduct> topProduct(Instant from, Instant to) {
        return jdbc.query("""
                SELECT l.product_id, MAX(l.product_name) AS name, SUM(l.quantity) AS units, SUM(l.subtotal) AS value
                  FROM bill_line l JOIN bill b ON b.id = l.bill_id
                 WHERE b.created_at >= ? AND b.created_at < ?
                 GROUP BY l.product_id
                 ORDER BY units DESC, value DESC, name ASC, l.product_id ASC
                 LIMIT 1
                """, (rs, i) -> new TopProduct(rs.getLong("product_id"), rs.getString("name"), rs.getLong("units"),
                rs.getBigDecimal("value")), Timestamp.from(from), Timestamp.from(to)).stream().findFirst();
    }

    /**
     * Pedidos creados en {@code [from, to)} que no están {@code CANCELLED} (D49): cantidad y consumo (suma de
     * {@code unit_price × quantity}).
     */
    public AmountCount ordersBetween(Instant from, Instant to) {
        return ordersAmount("", from, to);
    }

    /** Como {@link #ordersBetween} pero solo los que siguen abiertos ({@code PENDING} a {@code DELIVERED}). */
    public AmountCount openOrdersBetween(Instant from, Instant to) {
        return ordersAmount("AND o.status IN " + OPEN, from, to);
    }

    private AmountCount ordersAmount(String extra, Instant from, Instant to) {
        return jdbc.queryForObject("""
                SELECT COALESCE((SELECT SUM(i.unit_price * i.quantity)
                                   FROM order_item i JOIN customer_order o ON o.id = i.order_id
                                  WHERE o.status <> 'CANCELLED' %1$s AND o.created_at >= ? AND o.created_at < ?), 0),
                       (SELECT COUNT(*) FROM customer_order o
                         WHERE o.status <> 'CANCELLED' %1$s AND o.created_at >= ? AND o.created_at < ?)
                """.formatted(extra), (rs, i) -> new AmountCount(rs.getBigDecimal(1), rs.getLong(2)),
                Timestamp.from(from), Timestamp.from(to), Timestamp.from(from), Timestamp.from(to));
    }

    /**
     * Ítems de los pedidos no cancelados creados en {@code [from, to)} agrupados por producto; orden: unidades,
     * valor y nombre (luego id para que sea determinista).
     */
    public List<TopProduct> topProducts(Instant from, Instant to, int limit) {
        return jdbc.query("""
                SELECT i.product_id, MAX(i.product_name) AS name, SUM(i.quantity) AS units,
                       SUM(i.unit_price * i.quantity) AS value
                  FROM order_item i JOIN customer_order o ON o.id = i.order_id
                 WHERE o.status <> 'CANCELLED' AND o.created_at >= ? AND o.created_at < ?
                 GROUP BY i.product_id
                 ORDER BY units DESC, value DESC, name ASC, i.product_id ASC
                 LIMIT ?
                """, (rs, i) -> new TopProduct(rs.getLong("product_id"), rs.getString("name"), rs.getLong("units"),
                rs.getBigDecimal("value")), Timestamp.from(from), Timestamp.from(to), limit);
    }

    /** Facturas de {@code [from, to)} agrupadas por medio de pago y marca de transferencia histórica (solo los baldes con facturas). */
    public List<PaymentTotal> paymentTotals(Instant from, Instant to) {
        return jdbc.query("""
                SELECT payment_method, legacy_transfer, COUNT(*), SUM(total) FROM bill
                 WHERE created_at >= ? AND created_at < ? GROUP BY payment_method, legacy_transfer
                """, (rs, i) -> new PaymentTotal(PaymentMethod.valueOf(rs.getString(1)), rs.getBoolean(2),
                rs.getLong(3), rs.getBigDecimal(4)), Timestamp.from(from), Timestamp.from(to));
    }

    /** Facturas de {@code [from, to)}, de la más reciente a la más antigua. */
    public List<BillLine> billsDetail(Instant from, Instant to) {
        return jdbc.query("""
                SELECT b.number, b.created_at, COALESCE(t.number, 0) AS table_number, u.full_name, b.payment_method, b.legacy_transfer, b.total,
                       t.kind, t.customer_name AS account_customer, t.ticket_number
                  FROM bill b JOIN dining_table t ON t.id = b.table_id JOIN app_user u ON u.id = b.cashier_id
                 WHERE b.created_at >= ? AND b.created_at < ?
                 ORDER BY b.created_at DESC, b.id DESC
                """, (rs, i) -> new BillLine(rs.getString("number"), rs.getTimestamp("created_at").toInstant(),
                rs.getInt("table_number"), rs.getString("full_name"),
                PaymentMethod.valueOf(rs.getString("payment_method")), rs.getBoolean("legacy_transfer"),
                rs.getBigDecimal("total"), label(rs)), Timestamp.from(from), Timestamp.from(to));
    }

    /** Facturas de {@code [from, to)} para el CSV de ventas (D60), de la más antigua a la más reciente. */
    public List<SalesRow> salesRows(Instant from, Instant to) {
        return jdbc.query("""
                SELECT b.number, b.created_at, COALESCE(t.number, 0) AS table_number,
                       (SELECT string_agg(DISTINCT w.full_name, ', ')
                          FROM customer_order o JOIN app_user w ON w.id = o.waiter_id
                         WHERE o.bill_id = b.id) AS waiters,
                       u.full_name AS cashier, b.customer_name, b.customer_doc, b.payment_method, b.legacy_transfer,
                       COALESCE(b.transfer_reference, b.approval_code) AS reference, b.total,
                       t.kind, t.customer_name AS account_customer, t.ticket_number
                  FROM bill b JOIN dining_table t ON t.id = b.table_id JOIN app_user u ON u.id = b.cashier_id
                 WHERE b.created_at >= ? AND b.created_at < ?
                 ORDER BY b.created_at ASC, b.id ASC
                """, (rs, i) -> new SalesRow(rs.getString("number"), rs.getTimestamp("created_at").toInstant(),
                rs.getInt("table_number"), rs.getString("waiters"), rs.getString("cashier"),
                rs.getString("customer_name"), rs.getString("customer_doc"),
                PaymentMethod.valueOf(rs.getString("payment_method")), rs.getBoolean("legacy_transfer"),
                rs.getString("reference"),
                rs.getBigDecimal("total"), label(rs)), Timestamp.from(from), Timestamp.from(to));
    }

    /** "Mesa N" o "Nombre · Ticket N" de la mesa o cuenta de cliente de la factura (HU-39). */
    private static String label(ResultSet rs) throws SQLException {
        return AccountLabels.of("TAB".equals(rs.getString("kind")), rs.getInt("table_number"),
                rs.getString("account_customer"), rs.getObject("ticket_number", Long.class));
    }

    /** Turnos abiertos en {@code [from, to)} con sus sumas (D60). */
    public List<CashRow> cashRows(Instant from, Instant to) {
        return jdbc.query("""
                SELECT s.id, s.status, s.opened_at, s.closed_at, ou.full_name AS opened_by, cu.full_name AS closed_by,
                       s.opening_amount, s.expected_cash, s.counted_cash, s.difference,
                       COALESCE((SELECT SUM(b.total) FROM bill b
                                  WHERE b.cash_session_id = s.id AND b.payment_method = 'CASH'), 0) AS cash_sales,
                       COALESCE((SELECT SUM(m.amount) FROM cash_movement m
                                  WHERE m.cash_session_id = s.id AND m.type = 'IN'), 0) AS cash_in,
                       COALESCE((SELECT SUM(m.amount) FROM cash_movement m
                                  WHERE m.cash_session_id = s.id AND m.type = 'OUT'), 0) AS cash_out,
                       (SELECT SUM(c.denomination * c.quantity) FROM cash_count c
                         WHERE c.cash_session_id = s.id) AS saved_count
                  FROM cash_session s JOIN app_user ou ON ou.id = s.opened_by
                  LEFT JOIN app_user cu ON cu.id = s.closed_by
                 WHERE s.opened_at >= ? AND s.opened_at < ?
                 ORDER BY s.opened_at ASC, s.id ASC
                """, (rs, i) -> new CashRow(rs.getLong("id"), rs.getString("status"),
                rs.getTimestamp("opened_at").toInstant(),
                rs.getTimestamp("closed_at") == null ? null : rs.getTimestamp("closed_at").toInstant(),
                rs.getString("opened_by"), rs.getString("closed_by"), rs.getBigDecimal("opening_amount"),
                rs.getBigDecimal("cash_sales"), rs.getBigDecimal("cash_in"), rs.getBigDecimal("cash_out"),
                rs.getBigDecimal("expected_cash"), rs.getBigDecimal("counted_cash"), rs.getBigDecimal("difference"),
                rs.getBigDecimal("saved_count")), Timestamp.from(from), Timestamp.from(to));
    }

    /** Por turno y balde conciliable (medio + marca histórica, S14): facturas actuales y lo guardado (D55). */
    public List<ReconciliationRow> reconciliationRows(Instant from, Instant to) {
        return jdbc.query("""
                SELECT s.id AS session_id, m.method, m.legacy,
                       COALESCE((SELECT SUM(b.total) FROM bill b
                                  WHERE b.cash_session_id = s.id AND b.payment_method = m.method
                                    AND b.legacy_transfer = m.legacy), 0) AS live_total,
                       (SELECT COUNT(*) FROM bill b
                         WHERE b.cash_session_id = s.id AND b.payment_method = m.method
                           AND b.legacy_transfer = m.legacy) AS live_count,
                       r.expected AS saved_expected, r.reported AS saved_reported
                  FROM cash_session s
                  CROSS JOIN (VALUES ('CARD', false), ('TRANSFER', false), ('NEQUI', false), ('DAVIPLATA', false),
                                     ('TRANSFER', true)) AS m(method, legacy)
                  LEFT JOIN cash_reconciliation r ON r.cash_session_id = s.id AND r.payment_method = m.method
                                                 AND r.legacy = m.legacy
                 WHERE s.opened_at >= ? AND s.opened_at < ?
                """, (rs, i) -> new ReconciliationRow(rs.getLong("session_id"),
                PaymentMethod.valueOf(rs.getString("method")), rs.getBoolean("legacy"), rs.getBigDecimal("live_total"),
                rs.getLong("live_count"), rs.getBigDecimal("saved_expected"), rs.getBigDecimal("saved_reported")),
                Timestamp.from(from), Timestamp.from(to));
    }

    public record SalesRow(String number, Instant createdAt, int tableNumber, String waiters, String cashierName,
            String customerName, String customerDoc, PaymentMethod paymentMethod, boolean legacyTransfer, String reference,
            BigDecimal total, String accountLabel) {
    }

    public record CashRow(long id, String status, Instant openedAt, Instant closedAt, String openedBy,
            String closedBy, BigDecimal opening, BigDecimal cashSales, BigDecimal cashIn, BigDecimal cashOut,
            BigDecimal closedExpected, BigDecimal closedCounted, BigDecimal closedDifference,
            BigDecimal savedCount) {
    }

    public record ReconciliationRow(long sessionId, PaymentMethod method, boolean legacy, BigDecimal liveTotal, long liveCount,
            BigDecimal savedExpected, BigDecimal savedReported) {
    }

    public record PaymentTotal(PaymentMethod paymentMethod, boolean legacyTransfer, long bills, BigDecimal total) {
    }

    public record BillLine(String number, Instant createdAt, int tableNumber, String cashierName,
            PaymentMethod paymentMethod, boolean legacyTransfer, BigDecimal total, String accountLabel) {
    }

    public record AmountCount(BigDecimal amount, long count) {
    }

    public record ActiveOrders(long total, long ready) {
    }

    public record TableOccupancy(long occupied, long total) {
    }

    public record TopProduct(long productId, String name, long units, BigDecimal value) {
    }
}
