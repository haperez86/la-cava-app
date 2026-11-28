package co.lacava.gestion.cash.domain;

/** Movimiento manual de caja: entrada o salida de efectivo (docs/01 §2.4). */
public enum CashMovementType {

    IN("Entrada"),
    OUT("Salida");

    private final String label;

    CashMovementType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
