package co.lacava.gestion.cash.domain;

import java.math.BigDecimal;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * Conciliación de un medio de pago del turno (LCV-HU-32, D55): lo esperado por las facturas del turno, lo reportado
 * por el banco o el datáfono y su diferencia. Se guarda al guardar el arqueo y se recalcula al cerrar.
 */
@Entity
@Table(name = "cash_reconciliation")
public class CashReconciliation {

    @EmbeddedId
    private CashReconciliationId id;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal expected;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal reported;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal difference;

    @Column(name = "bills_count", nullable = false)
    private int billsCount;

    protected CashReconciliation() {
    }

    public CashReconciliation(Long sessionId, ReconciliationBucket bucket, BigDecimal expected, BigDecimal reported,
            int billsCount) {
        this.id = new CashReconciliationId(sessionId, bucket);
        reconcile(expected, reported, billsCount);
    }

    /** Reemplaza los valores guardados (el arqueo se puede volver a guardar y el cierre recalcula el esperado). */
    public void reconcile(BigDecimal expected, BigDecimal reported, int billsCount) {
        this.expected = expected;
        this.reported = reported;
        this.billsCount = billsCount;
        this.difference = reported.subtract(expected);
    }

    public CashReconciliationId getId() {
        return id;
    }

    public ReconciledMethod getPaymentMethod() {
        return id.getPaymentMethod();
    }

    public ReconciliationBucket getBucket() {
        return id.bucket();
    }

    public BigDecimal getExpected() {
        return expected;
    }

    public BigDecimal getReported() {
        return reported;
    }

    public BigDecimal getDifference() {
        return difference;
    }

    public int getBillsCount() {
        return billsCount;
    }
}
