package co.lacava.gestion.cash.domain;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * Cantidad contada de una denominación en el arqueo de un turno. Se guarda completo (incluye
 * cantidades en 0) y se reemplaza al volver a guardar.
 */
@Entity
@Table(name = "cash_count")
public class CashCount {

    @EmbeddedId
    private CashCountId id;

    @Column(nullable = false)
    private int quantity;

    protected CashCount() {
    }

    public CashCount(Long sessionId, int denomination, int quantity) {
        this.id = new CashCountId(sessionId, denomination);
        this.quantity = quantity;
    }

    public CashCountId getId() {
        return id;
    }

    public int getDenomination() {
        return id.getDenomination();
    }

    public int getQuantity() {
        return quantity;
    }
}
