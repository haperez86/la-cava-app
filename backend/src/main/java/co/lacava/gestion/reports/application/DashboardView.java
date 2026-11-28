package co.lacava.gestion.reports.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import co.lacava.gestion.orders.domain.OrderStatus;
import co.lacava.gestion.tables.application.TableView;

/**
 * Indicadores del dashboard (LCV-HU-19, D48). {@code admin} solo viaja para el Administrador: el cajero no recibe
 * esos campos (el JSON ni siquiera trae la clave). {@code tables} y {@code activity} son los bloques de la demo:
 * estados de mesa y últimos pedidos, para ambos roles.
 */
public record DashboardView(SalesToday salesToday, ActiveOrders activeOrders, OccupiedTables occupiedTables,
        Receivable receivable, List<TableView> tables, List<RecentOrder> activity,
        @JsonInclude(JsonInclude.Include.NON_NULL) AdminSection admin) {

    /** Ventas cobradas hoy: suma de {@code bill.total} y cantidad de facturas. */
    public record SalesToday(BigDecimal total, long bills) {
    }

    /** Pedidos activos (PENDING + IN_PREPARATION + READY) y cuántos están READY. */
    public record ActiveOrders(long count, long ready) {
    }

    /** Mesas activas con pedidos abiertos sobre el total de mesas activas. */
    public record OccupiedTables(long occupied, long total) {
    }

    /** Suma de los pedidos abiertos y cuántas mesas la componen. */
    public record Receivable(BigDecimal total, long tables) {
    }

    /** Pedido reciente de la demo: sin ítems, solo lo que muestra la fila de actividad. */
    public record RecentOrder(long id, int tableNumber, String waiterName, Instant createdAt, OrderStatus status,
            BigDecimal total) {
    }

    /** Solo Administrador: {@code topProduct} es null si el mes no tiene ventas. */
    public record AdminSection(TopProduct topProduct, long outOfStock, long expiring, long expired) {
    }

    public record TopProduct(long productId, String name, long units, BigDecimal value) {
    }
}
