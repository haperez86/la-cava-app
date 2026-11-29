package co.lacava.gestion.reports.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import co.lacava.gestion.orders.domain.OrderStatus;
import co.lacava.gestion.tables.application.TabView;

/**
 * Indicadores del dashboard (LCV-HU-19, D48). {@code admin} solo viaja para el Administrador: el cajero no recibe
 * esos campos (el JSON ni siquiera trae la clave). {@code tables} y {@code activity} son los bloques de la demo:
 * cuentas abiertas y últimos pedidos, para ambos roles.
 */
public record DashboardView(SalesToday salesToday, ActiveOrders activeOrders, OpenAccounts openAccounts,
        Receivable receivable, List<TabView> accounts, List<RecentOrder> activity,
        @JsonInclude(JsonInclude.Include.NON_NULL) AdminSection admin) {

    /** Ventas cobradas hoy: suma de {@code bill.total} y cantidad de facturas. */
    public record SalesToday(BigDecimal total, long bills) {
    }

    /** Pedidos activos (PENDING + IN_PREPARATION + READY) y cuántos están READY. */
    public record ActiveOrders(long count, long ready) {
    }

    /** Cuentas de cliente abiertas (HU-38, D65) y cuántas tienen algún pedido Listo (READY). */
    public record OpenAccounts(long count, long ready) {
    }

    /** Total por cobrar (suma de los pedidos abiertos) y cuántas cuentas lo componen. */
    public record Receivable(BigDecimal total, long accounts) {
    }

    /** Pedido reciente de la demo: sin ítems, solo lo que muestra la fila de actividad. */
    public record RecentOrder(long id, String account, String waiterName, Instant createdAt, OrderStatus status,
            BigDecimal total) {
    }

    /** Solo Administrador: {@code topProduct} es null si el mes no tiene ventas. */
    public record AdminSection(TopProduct topProduct, long outOfStock, long expiring, long expired) {
    }

    public record TopProduct(long productId, String name, long units, BigDecimal value) {
    }
}
