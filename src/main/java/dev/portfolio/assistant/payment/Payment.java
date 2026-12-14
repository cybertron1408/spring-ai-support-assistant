package dev.portfolio.assistant.payment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "payment")
public class Payment {

    @Id
    private String id;

    @Column(name = "customer_id", nullable = false)
    private String customerId;

    @Column(name = "order_id", nullable = false)
    private String orderId;

    @Column(nullable = false)
    private String description;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(name = "refunded_minor", nullable = false)
    private long refundedMinor;

    @Column(nullable = false, length = 3)
    @JdbcTypeCode(SqlTypes.CHAR)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentMethod method;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentStatus status;

    @Column(name = "failure_reason")
    private String failureReason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Version
    private long version;

    protected Payment() {
    }

    public Payment(String id, String customerId, String orderId, String description, long amountMinor,
            String currency, PaymentMethod method, PaymentStatus status, String failureReason, Instant createdAt) {
        this.id = id;
        this.customerId = customerId;
        this.orderId = orderId;
        this.description = description;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.method = method;
        this.status = status;
        this.failureReason = failureReason;
        this.createdAt = createdAt;
    }

    /** What is left to refund. Zero unless the payment holds money. */
    public long refundableMinor() {
        return status.holdsMoney() ? amountMinor - refundedMinor : 0;
    }

    /** Records money given back (an approved refund), and moves the status accordingly. */
    public void recordRefund(long minor) {
        if (!status.holdsMoney()) {
            throw new IllegalStateException("Payment " + id + " is " + status + ", nothing to refund");
        }
        if (minor <= 0 || minor > refundableMinor()) {
            throw new IllegalArgumentException("Refund of " + minor + " is not between 1 and " + refundableMinor());
        }
        refundedMinor += minor;
        status = refundedMinor == amountMinor ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED;
    }

    /** Demo data only: marks part of the payment as refunded before the demo starts. */
    public Payment withRefunded(long minor) {
        recordRefund(minor);
        return this;
    }

    public String getId() {
        return id;
    }

    public String getCustomerId() {
        return customerId;
    }

    public String getOrderId() {
        return orderId;
    }

    public String getDescription() {
        return description;
    }

    public long getAmountMinor() {
        return amountMinor;
    }

    public long getRefundedMinor() {
        return refundedMinor;
    }

    public String getCurrency() {
        return currency;
    }

    public PaymentMethod getMethod() {
        return method;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
