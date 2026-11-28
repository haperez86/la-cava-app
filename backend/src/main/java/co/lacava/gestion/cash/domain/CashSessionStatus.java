package co.lacava.gestion.cash.domain;

/** Estado del turno de caja: solo uno puede estar abierto (docs/01 §2.4). */
public enum CashSessionStatus {
    OPEN,
    CLOSED
}
