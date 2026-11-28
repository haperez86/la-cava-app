package co.lacava.gestion.reports.infrastructure;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import co.lacava.gestion.billing.domain.PaymentMethod;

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
                  FROM dining_table t WHERE t.active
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

    /** Facturas de {@code [from, to)} agrupadas por medio de pago (solo los medios con facturas). */
    public List<PaymentTotal> paymentTotals(Instant from, Instant to) {
        return jdbc.query("""
                SELECT payment_method, COUNT(*), SUM(total) FROM bill
                 WHERE created_at >= ? AND created_at < ? GROUP BY payment_method
                """, (rs, i) -> new PaymentTotal(PaymentMethod.valueOf(rs.getString(1)), rs.getLong(2),
                rs.getBigDecimal(3)), Timestamp.from(from), Timestamp.from(to));
    }

    /** Facturas de {@code [from, to)}, de la más reciente a la más antigua. */
    public List<BillLine> billsDetail(Instant from, Instant to) {
        return jdbc.query("""
                SELECT b.number, b.created_at, t.number AS table_number, u.full_name, b.payment_method, b.total
                  FROM bill b JOIN dining_table t ON t.id = b.table_id JOIN app_user u ON u.id = b.cashier_id
                 WHERE b.created_at >= ? AND b.created_at < ?
                 ORDER BY b.created_at DESC, b.id DESC
                """, (rs, i) -> new BillLine(rs.getString("number"), rs.getTimestamp("created_at").toInstant(),
                rs.getInt("table_number"), rs.getString("full_name"),
                PaymentMethod.valueOf(rs.getString("payment_method")), rs.getBigDecimal("total")),
                Timestamp.from(from), Timestamp.from(to));
    }

    public record PaymentTotal(PaymentMethod paymentMethod, long bills, BigDecimal total) {
    }

    public record BillLine(String number, Instant createdAt, int tableNumber, String cashierName,
            PaymentMethod paymentMethod, BigDecimal total) {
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
