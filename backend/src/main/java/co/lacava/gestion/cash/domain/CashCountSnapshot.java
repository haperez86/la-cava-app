package co.lacava.gestion.cash.domain;

import java.math.BigDecimal;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * Lo esperado de un balde digital cuando se guardó el conteo (total y número de facturas del turno). El cierre lo
 * compara con el estado en vivo para detectar cobros posteriores al conteo (S16).
 */
@Entity
@Table(name = "cash_count_snapshot")
public class CashCountSnapshot {

    @EmbeddedId
    private CashReconciliationId id;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal total;

    @Column(name = "bills_count", nullable = false)
    private int billsCount;

    protected CashCountSnapshot() {
    }

    public CashCountSnapshot(Long sessionId, ReconciliationBucket bucket, BigDecimal total, int billsCount) {
        this.id = new CashReconciliationId(sessionId, bucket);
        this.total = total;
        this.billsCount = billsCount;
    }

    public ReconciliationBucket getBucket() {
        return id.bucket();
    }

    public BigDecimal getTotal() {
        return total;
    }

    public int getBillsCount() {
        return billsCount;
    }
}
