package co.lacava.gestion.cash.application;

import java.math.BigDecimal;
import java.time.Instant;

/** Factura del turno de un medio conciliable, para revisarla una por una (CA4 de HU-32). */
public record ReconciliationBillView(String number, Instant createdAt, int tableNumber, BigDecimal total,
        String approvalCode, String transferReference, String accountLabel) {
}
