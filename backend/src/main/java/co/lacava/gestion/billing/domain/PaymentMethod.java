package co.lacava.gestion.billing.domain;

/**
 * Medio de pago de una factura (docs/02, bill.payment_method). {@code NEQUI} y {@code DAVIPLATA} son medios
 * independientes de {@code TRANSFER} (S1); el orden de los valores es el de los informes.
 */
public enum PaymentMethod {
    CASH,
    TRANSFER,
    CARD,
    NEQUI,
    DAVIPLATA;

    /**
     * Rótulo al usuario (S14): {@code TRANSFER} de antes de la migración V15 es «Transferencia sin especificar». Misma
     * convención que {@code paymentMethodLabel} del frontend.
     */
    public String label(boolean legacyTransfer) {
        return switch (this) {
            case CASH -> "Efectivo";
            case TRANSFER -> legacyTransfer ? "Transferencia sin especificar" : "Transferencia";
            case CARD -> "Datáfono";
            case NEQUI -> "Nequi";
            case DAVIPLATA -> "Daviplata";
        };
    }

    /** Medios que exigen la referencia de la transferencia digital o bancaria. */
    public boolean requiresReference() {
        return this == TRANSFER || this == NEQUI || this == DAVIPLATA;
    }
}
