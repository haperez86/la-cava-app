package co.lacava.gestion.inventory.domain;

/** Tipos de movimiento de existencias (docs/02-modelo-datos.md, stock_movement). */
public enum MovementType {
    LOT_IN,
    SALE,
    ORDER_CANCEL_RETURN,
    WASTE_OUT,
    DAMAGED_OUT,
    INTERNAL_USE_OUT,
    ADJUSTMENT_OUT,
    /** Salida manual con tipo configurable (D58); los cuatro anteriores quedan solo en el histórico. */
    MANUAL_OUT,
    EXPIRED_WRITE_OFF,
    ADJUSTMENT_IN
}
