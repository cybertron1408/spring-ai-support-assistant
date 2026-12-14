package dev.portfolio.assistant.web;

import dev.portfolio.assistant.payment.Customer;
import dev.portfolio.assistant.payment.Money;
import dev.portfolio.assistant.payment.Payment;
import dev.portfolio.assistant.refund.RefundRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public final class Dtos {

    private Dtos() {
    }

    /** @param sessionId the conversation to continue; leave it out to start a new one */
    public record ChatRequest(String sessionId, @NotBlank String message) {
    }

    public record TriageRequest(@Size(max = 200) String subject, @NotBlank String body) {
    }

    public record DecisionRequest(@NotBlank @Size(max = 80) String staff, @Size(max = 500) String note) {
    }

    public record CustomerView(String id, String name, String email) {

        static CustomerView of(Customer c) {
            return new CustomerView(c.getId(), c.getName(), c.getEmail());
        }
    }

    public record PaymentView(String id, String orderId, String description, String amount, String refunded,
            String refundable, String method, String status, String failureReason, Instant createdAt) {

        static PaymentView of(Payment p) {
            return new PaymentView(p.getId(), p.getOrderId(), p.getDescription(),
                    Money.format(p.getAmountMinor(), p.getCurrency()),
                    Money.format(p.getRefundedMinor(), p.getCurrency()),
                    Money.format(p.refundableMinor(), p.getCurrency()), p.getMethod().name(), p.getStatus().name(),
                    p.getFailureReason(), p.getCreatedAt());
        }
    }

    public record RefundRequestView(String reference, String paymentId, String customerId, String amount,
            String reason, String status, String requestedVia, String sessionId, Instant createdAt,
            Instant decidedAt, String decidedBy, String decisionNote) {

        static RefundRequestView of(RefundRequest r) {
            return new RefundRequestView(r.getReference(), r.getPaymentId(), r.getCustomerId(),
                    Money.format(r.getAmountMinor(), r.getCurrency()), r.getReason(), r.getStatus().name(),
                    r.getRequestedVia().name(), r.getSessionId(), r.getCreatedAt(), r.getDecidedAt(),
                    r.getDecidedBy(), r.getDecisionNote());
        }
    }

    public record InfoView(String chatProvider, String chatModel, String embeddingModel, boolean helpCentreIndexed,
            long helpArticles, int helpSections, long refundWindowDays) {
    }
}
