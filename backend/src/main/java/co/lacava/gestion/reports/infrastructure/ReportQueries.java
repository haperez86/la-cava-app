package co.lacava.gestion.reports.infrastructure;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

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

    public record AmountCount(BigDecimal amount, long count) {
    }

    public record ActiveOrders(long total, long ready) {
    }

    public record TableOccupancy(long occupied, long total) {
    }

    public record TopProduct(long productId, String name, long units, BigDecimal value) {
    }
}
