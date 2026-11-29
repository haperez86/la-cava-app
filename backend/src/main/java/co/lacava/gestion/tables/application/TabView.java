package co.lacava.gestion.tables.application;

import java.math.BigDecimal;

/**
 * Cuenta de cliente abierta (D61): nombre, ticket y resumen de sus pedidos abiertos ({@code waiterName} es
 * {@code null} si aún no tiene pedidos).
 */
public record TabView(Long id, String customerName, long ticketNumber, int openOrders, BigDecimal total,
        TableStage stage, String waiterName) {
}
