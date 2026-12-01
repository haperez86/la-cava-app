package co.lacava.gestion.cash.domain;

/**
 * Medios de pago que se concilian en el arqueo (D55, S1). Es un enum propio de {@code cash} para no depender del
 * paquete {@code billing}; sus nombres coinciden con {@code bill.payment_method}. El efectivo no se concilia: se cuenta.
 */
public enum ReconciledMethod {

    TRANSFER("Transferencia"),
    CARD("Datáfono"),
    NEQUI("Nequi"),
    DAVIPLATA("Daviplata");

    private final String label;

    ReconciledMethod(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
