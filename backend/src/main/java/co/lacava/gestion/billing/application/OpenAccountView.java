package co.lacava.gestion.billing.application;

import java.math.BigDecimal;
import java.util.List;

/**
 * Cuenta abierta de una mesa o de un cliente para cobrar: ítems consolidados, total, cantidad de pedidos y cuántos aún
 * no están entregados ("N sin entregar", CA2). {@code customerName} y {@code ticketNumber} solo vienen en las cuentas
 * de cliente (D61; {@code null} en mesas, cuyo {@code tableNumber} es 0 en las cuentas de cliente).
 */
public record OpenAccountView(Long tableId, int tableNumber, List<AccountLine> items, BigDecimal total,
        int orderCount, int undeliveredOrders, String customerName, Long ticketNumber) {
}
