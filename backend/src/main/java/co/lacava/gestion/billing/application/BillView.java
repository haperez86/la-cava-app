package co.lacava.gestion.billing.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import co.lacava.gestion.billing.domain.PaymentMethod;

/** Factura emitida con sus líneas (respuesta de {@code POST /billing/tables/{id}/pay}). */
public record BillView(Long id, String number, Long tableId, int tableNumber, PaymentMethod paymentMethod,
        String approvalCode, BigDecimal receivedAmount, BigDecimal changeAmount, BigDecimal total,
        String customerName, String customerDoc, String customerEmail, String cashierName, Instant createdAt,
        List<AccountLine> lines) {
}
