package co.lacava.gestion.tables.domain;

import java.time.Instant;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import co.lacava.gestion.shared.AccountLabels;

/**
 * Mesa del restaurante con su token de QR (HMAC) y PIN de respaldo (D12, D35), o cuenta de cliente sin QR
 * ({@code TAB}, D61 y D62).
 */
@Entity
@Table(name = "dining_table")
public class DiningTable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private TableKind kind = TableKind.TABLE;

    /** Solo {@code TABLE}; las cuentas de cliente no tienen número (D62). */
    @Column(unique = true)
    private Integer number;

    @Column(name = "qr_token", unique = true, length = 64)
    private String qrToken;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 4)
    private String pin;

    @Column(name = "customer_name", length = 80)
    private String customerName;

    @Column(name = "ticket_number")
    private Long ticketNumber;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "token_rotated_at", nullable = false)
    private Instant tokenRotatedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected DiningTable() {
    }

    public DiningTable(int number, String qrToken, String pin, Instant now) {
        this.number = number;
        this.qrToken = qrToken;
        this.pin = pin;
        this.active = true;
        this.tokenRotatedAt = now;
        this.createdAt = now;
    }

    /** Cuenta de cliente sin QR ni PIN, con su número de ticket (D61, D62). */
    public static DiningTable tab(String customerName, long ticketNumber, Instant now) {
        DiningTable tab = new DiningTable();
        tab.kind = TableKind.TAB;
        tab.customerName = customerName;
        tab.ticketNumber = ticketNumber;
        tab.active = true;
        tab.tokenRotatedAt = now;
        tab.createdAt = now;
        return tab;
    }

    /** Nuevo token y PIN: el QR y el PIN anteriores dejan de servir (CA3). */
    public void rotate(String newToken, String newPin, Instant now) {
        this.qrToken = newToken;
        this.pin = newPin;
        this.tokenRotatedAt = now;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public boolean isTab() {
        return kind == TableKind.TAB;
    }

    /** Una cuenta de cliente cobrada ya no admite pedidos ni se lista. */
    public boolean isClosed() {
        return closedAt != null;
    }

    public void close(Instant now) {
        this.closedAt = now;
    }

    /** Número para las vistas que lo exponen como entero: 0 en cuentas de cliente, que no tienen número. */
    public int displayNumber() {
        return number == null ? 0 : number;
    }

    /** Texto de la cuenta para avisos: "Mesa N" o "Nombre (ticket N)" (HU-38). */
    public String accountLabel() {
        return isTab() ? customerName + " (ticket " + ticketNumber + ")" : "Mesa " + displayNumber();
    }

    /** Texto de la cuenta en pantallas: "Mesa N" o "Nombre · Ticket N" (HU-38). */
    public String displayLabel() {
        return AccountLabels.of(isTab(), number, customerName, ticketNumber);
    }

    public Long getId() {
        return id;
    }

    public TableKind getKind() {
        return kind;
    }

    public Integer getNumber() {
        return number;
    }

    public String getQrToken() {
        return qrToken;
    }

    public String getPin() {
        return pin;
    }

    public String getCustomerName() {
        return customerName;
    }

    public Long getTicketNumber() {
        return ticketNumber;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getTokenRotatedAt() {
        return tokenRotatedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    /** Nunca incluye el token ni el PIN. */
    @Override
    public String toString() {
        return "DiningTable[id=" + id + ", kind=" + kind + ", number=" + number + ", active=" + active + "]";
    }
}
