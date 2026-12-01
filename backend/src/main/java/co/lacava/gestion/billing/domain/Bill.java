package co.lacava.gestion.billing.domain;

import java.math.BigDecimal;
import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** Factura del cobro de la cuenta de una mesa (LCV-HU-17, D46). Inmutable salvo por {@code @Version}. */
@Entity
@Table(name = "bill")
public class Bill {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 16, updatable = false)
    private String number;

    @Column(name = "table_id", nullable = false, updatable = false)
    private Long tableId;

    @Column(name = "cash_session_id", nullable = false, updatable = false)
    private Long cashSessionId;

    @Column(name = "cashier_id", nullable = false, updatable = false)
    private Long cashierId;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, length = 10, updatable = false)
    private PaymentMethod paymentMethod;

    @Column(name = "approval_code", length = 40, updatable = false)
    private String approvalCode;

    @Column(name = "transfer_reference", length = 40, updatable = false)
    private String transferReference;

    @Column(name = "received_amount", precision = 14, scale = 2, updatable = false)
    private BigDecimal receivedAmount;

    @Column(name = "change_amount", precision = 14, scale = 2, updatable = false)
    private BigDecimal changeAmount;

    @Column(nullable = false, precision = 14, scale = 2, updatable = false)
    private BigDecimal total;

    @Column(name = "customer_name", length = 80, updatable = false)
    private String customerName;

    @Column(name = "customer_doc", length = 30, updatable = false)
    private String customerDoc;

    @Column(name = "customer_email", length = 120, updatable = false)
    private String customerEmail;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * {@code true} solo en los cobros {@code TRANSFER} anteriores a la migración V15 (S14): transferencia sin
     * especificar. Los cobros nuevos nunca llevan la marca.
     */
    @Column(name = "legacy_transfer", nullable = false, updatable = false)
    private boolean legacyTransfer;

    @Version
    private long version;

    protected Bill() {
    }

    public Bill(String number, Long tableId, Long cashSessionId, Long cashierId, PaymentMethod paymentMethod,
            String approvalCode, String transferReference, BigDecimal receivedAmount, BigDecimal changeAmount,
            BigDecimal total, String customerName, String customerDoc, String customerEmail, Instant createdAt) {
        this.number = number;
        this.tableId = tableId;
        this.cashSessionId = cashSessionId;
        this.cashierId = cashierId;
        this.paymentMethod = paymentMethod;
        this.approvalCode = approvalCode;
        this.transferReference = transferReference;
        this.receivedAmount = receivedAmount;
        this.changeAmount = changeAmount;
        this.total = total;
        this.customerName = customerName;
        this.customerDoc = customerDoc;
        this.customerEmail = customerEmail;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public String getNumber() {
        return number;
    }

    public Long getTableId() {
        return tableId;
    }

    public Long getCashSessionId() {
        return cashSessionId;
    }

    public Long getCashierId() {
        return cashierId;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public String getApprovalCode() {
        return approvalCode;
    }

    public String getTransferReference() {
        return transferReference;
    }

    public BigDecimal getReceivedAmount() {
        return receivedAmount;
    }

    public BigDecimal getChangeAmount() {
        return changeAmount;
    }

    public BigDecimal getTotal() {
        return total;
    }

    public String getCustomerName() {
        return customerName;
    }

    public String getCustomerDoc() {
        return customerDoc;
    }

    public String getCustomerEmail() {
        return customerEmail;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public boolean isLegacyTransfer() {
        return legacyTransfer;
    }

    public long getVersion() {
        return version;
    }
}
