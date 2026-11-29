package co.lacava.gestion.cash.domain;

import java.io.Serializable;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

/** Clave compuesta de la conciliación: turno + medio de pago (D55). */
@Embeddable
public class CashReconciliationId implements Serializable {

    private static final long serialVersionUID = 1L;

    @Column(name = "cash_session_id", nullable = false)
    private Long sessionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, length = 10)
    private ReconciledMethod paymentMethod;

    protected CashReconciliationId() {
    }

    public CashReconciliationId(Long sessionId, ReconciledMethod paymentMethod) {
        this.sessionId = sessionId;
        this.paymentMethod = paymentMethod;
    }

    public Long getSessionId() {
        return sessionId;
    }

    public ReconciledMethod getPaymentMethod() {
        return paymentMethod;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CashReconciliationId that)) {
            return false;
        }
        return Objects.equals(sessionId, that.sessionId) && paymentMethod == that.paymentMethod;
    }

    @Override
    public int hashCode() {
        return Objects.hash(sessionId, paymentMethod);
    }
}
