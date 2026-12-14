package dev.portfolio.assistant.refund;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A request to give money back. The assistant can only create one; a member of staff decides. Approving it is
 * where a real system would call the payment gateway's refund API.
 */
@Entity
@Table(name = "refund_request")
public class RefundRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String reference;

    @Column(name = "payment_id", nullable = false)
    private String paymentId;

    @Column(name = "customer_id", nullable = false)
    private String customerId;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(nullable = false, length = 3)
    @JdbcTypeCode(SqlTypes.CHAR)
    private String currency;

    @Column(nullable = false)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RefundStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "requested_via", nullable = false)
    private RequestedVia requestedVia;

    @Column(name = "session_id")
    private String sessionId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "decided_by")
    private String decidedBy;

    @Column(name = "decision_note")
    private String decisionNote;

    @Version
    private long version;

    protected RefundRequest() {
    }

    RefundRequest(String reference, String paymentId, String customerId, long amountMinor, String currency,
            String reason, RequestedVia requestedVia, String sessionId, Instant createdAt) {
        this.reference = reference;
        this.paymentId = paymentId;
        this.customerId = customerId;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.reason = reason;
        this.status = RefundStatus.PENDING_APPROVAL;
        this.requestedVia = requestedVia;
        this.sessionId = sessionId;
        this.createdAt = createdAt;
    }

    void decide(RefundStatus decision, String staff, String note, Instant at) {
        if (status != RefundStatus.PENDING_APPROVAL) {
            throw new RefundExceptions.AlreadyDecidedException(reference, status);
        }
        this.status = decision;
        this.decidedBy = staff;
        this.decisionNote = note;
        this.decidedAt = at;
    }

    public Long getId() {
        return id;
    }

    public String getReference() {
        return reference;
    }

    public String getPaymentId() {
        return paymentId;
    }

    public String getCustomerId() {
        return customerId;
    }

    public long getAmountMinor() {
        return amountMinor;
    }

    public String getCurrency() {
        return currency;
    }

    public String getReason() {
        return reason;
    }

    public RefundStatus getStatus() {
        return status;
    }

    public RequestedVia getRequestedVia() {
        return requestedVia;
    }

    public String getSessionId() {
        return sessionId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }

    public String getDecidedBy() {
        return decidedBy;
    }

    public String getDecisionNote() {
        return decisionNote;
    }
}
