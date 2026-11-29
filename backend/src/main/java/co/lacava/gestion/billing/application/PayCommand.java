package co.lacava.gestion.billing.application;

import java.math.BigDecimal;

import co.lacava.gestion.billing.domain.PaymentMethod;

/** Datos del cobro tal como llegan del cliente, sin normalizar. */
public record PayCommand(PaymentMethod paymentMethod, BigDecimal receivedAmount, String approvalCode,
        String transferReference, String customerName, String customerDoc, String customerEmail) {
}
