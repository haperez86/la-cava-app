package co.lacava.gestion.billing.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import co.lacava.gestion.billing.domain.PaymentMethod;

/**
 * Factura completa para imprimir (spec §7, D47): respuesta de {@code POST /billing/tables/{id}/pay} y de
 * {@code GET /billing/bills/{number}}. {@code waiterNames} son los meseros de los pedidos facturados.
 */
public record BillView(Long id, String number, Long tableId, int tableNumber, PaymentMethod paymentMethod,
        boolean legacyTransfer, String approvalCode, String transferReference, BigDecimal receivedAmount, BigDecimal changeAmount, BigDecimal total,
        String customerName, String customerDoc, String customerEmail, String cashierName, Instant createdAt,
        List<AccountLine> lines, List<String> waiterNames, BusinessProperties business, String accountLabel) {
}
