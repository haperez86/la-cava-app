package co.lacava.gestion.billing.application;

import java.math.BigDecimal;
import java.util.List;

/**
 * Cuenta abierta de una mesa para cobrar: ítems consolidados, total, cantidad de pedidos y cuántos aún no están
 * entregados ("N sin entregar", CA2).
 */
public record OpenAccountView(Long tableId, int tableNumber, List<AccountLine> items, BigDecimal total,
        int orderCount, int undeliveredOrders) {
}
