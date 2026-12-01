package co.lacava.gestion.cash.domain;

import java.io.Serializable;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

/** Clave compuesta de la conciliación: turno + medio de pago + marca histórica (D55, S14). */
@Embeddable
public class CashReconciliationId implements Serializable {

    private static final long serialVersionUID = 1L;

    @Column(name = "cash_session_id", nullable = false)
    private Long sessionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, length = 10)
    private ReconciledMethod paymentMethod;

    @Column(name = "legacy", nullable = false)
    private boolean legacy;

    protected CashReconciliationId() {
    }

    public CashReconciliationId(Long sessionId, ReconciliationBucket bucket) {
        this.sessionId = sessionId;
        this.paymentMethod = bucket.method();
        this.legacy = bucket.legacy();
    }

    public Long getSessionId() {
        return sessionId;
    }

    public ReconciledMethod getPaymentMethod() {
        return paymentMethod;
    }

    public boolean isLegacy() {
        return legacy;
    }

    public ReconciliationBucket bucket() {
        return new ReconciliationBucket(paymentMethod, legacy);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CashReconciliationId that)) {
            return false;
        }
        return Objects.equals(sessionId, that.sessionId) && paymentMethod == that.paymentMethod
                && legacy == that.legacy;
    }

    @Override
    public int hashCode() {
        return Objects.hash(sessionId, paymentMethod, legacy);
    }
}
