package co.lacava.gestion.cash.domain;

import java.math.BigDecimal;
import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import co.lacava.gestion.users.domain.AppUser;

/** Turno de caja: base inicial, usuario de apertura y, al cerrar, el resultado del arqueo. */
@Entity
@Table(name = "cash_session")
public class CashSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private CashSessionStatus status;

    @Column(name = "opening_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal openingAmount;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "opened_by", nullable = false, updatable = false)
    private AppUser openedBy;

    @Column(name = "opened_at", nullable = false, updatable = false)
    private Instant openedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "closed_by")
    private AppUser closedBy;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "expected_cash", precision = 14, scale = 2)
    private BigDecimal expectedCash;

    @Column(name = "counted_cash", precision = 14, scale = 2)
    private BigDecimal countedCash;

    @Column(precision = 14, scale = 2)
    private BigDecimal difference;

    protected CashSession() {
    }

    public CashSession(BigDecimal openingAmount, AppUser openedBy, Instant openedAt) {
        this.status = CashSessionStatus.OPEN;
        this.openingAmount = openingAmount;
        this.openedBy = openedBy;
        this.openedAt = openedAt;
    }

    /** Cierra el turno con el último arqueo guardado. */
    public void close(AppUser closedBy, Instant closedAt, BigDecimal expectedCash, BigDecimal countedCash) {
        if (status != CashSessionStatus.OPEN) {
            throw new IllegalStateException("El turno ya está cerrado.");
        }
        this.status = CashSessionStatus.CLOSED;
        this.closedBy = closedBy;
        this.closedAt = closedAt;
        this.expectedCash = expectedCash;
        this.countedCash = countedCash;
        this.difference = countedCash.subtract(expectedCash);
    }

    public Long getId() {
        return id;
    }

    public CashSessionStatus getStatus() {
        return status;
    }

    public BigDecimal getOpeningAmount() {
        return openingAmount;
    }

    public AppUser getOpenedBy() {
        return openedBy;
    }

    public Instant getOpenedAt() {
        return openedAt;
    }

    public AppUser getClosedBy() {
        return closedBy;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public BigDecimal getExpectedCash() {
        return expectedCash;
    }

    public BigDecimal getCountedCash() {
        return countedCash;
    }

    public BigDecimal getDifference() {
        return difference;
    }
}
