package co.lacava.gestion.cash.domain;

import java.io.Serializable;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** Clave compuesta del arqueo: turno + denominación (docs/02-modelo-datos.md). */
@Embeddable
public class CashCountId implements Serializable {

    private static final long serialVersionUID = 1L;

    @Column(name = "cash_session_id", nullable = false)
    private Long sessionId;

    @Column(nullable = false)
    private int denomination;

    protected CashCountId() {
    }

    public CashCountId(Long sessionId, int denomination) {
        this.sessionId = sessionId;
        this.denomination = denomination;
    }

    public Long getSessionId() {
        return sessionId;
    }

    public int getDenomination() {
        return denomination;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CashCountId that)) {
            return false;
        }
        return denomination == that.denomination && Objects.equals(sessionId, that.sessionId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(sessionId, denomination);
    }
}
