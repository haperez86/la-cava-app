package co.lacava.gestion.billing.application;

import java.math.BigDecimal;
import java.time.Instant;

import co.lacava.gestion.billing.domain.PaymentMethod;

/** Fila de {@code GET /billing/bills}: lo necesario para listar y elegir la factura que se reimprime (D47). */
public record BillSummary(String number, int tableNumber, PaymentMethod paymentMethod, boolean legacyTransfer, BigDecimal total,
        String cashierName, String customerName, Instant createdAt, String accountLabel) {
}
