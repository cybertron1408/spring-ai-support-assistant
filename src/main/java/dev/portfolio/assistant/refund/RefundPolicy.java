package dev.portfolio.assistant.refund;

import dev.portfolio.assistant.payment.Money;
import dev.portfolio.assistant.payment.Payment;
import dev.portfolio.assistant.payment.ShopTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The refund rules, in code. The model never decides whether a refund is allowed: it asks, and these rules answer.
 * The messages are written so the assistant can pass them on to the customer as they are.
 */
@Component
public class RefundPolicy {

    private final Clock clock;

    private final Duration window;

    public RefundPolicy(Clock clock, @Value("${app.refunds.window}") Duration window) {
        this.clock = clock;
        this.window = window;
    }

    public record Check(boolean allowed, long amountMinor, String reason) {

        static Check refuse(String reason) {
            return new Check(false, 0, reason);
        }
    }

    /**
     * @param requestedMinor the amount asked for, or {@code null} for everything that is left
     * @param pending a refund request on this payment that still waits for a decision, or {@code null}
     */
    public Check check(Payment payment, Long requestedMinor, RefundRequest pending) {
        String id = payment.getId();
        switch (payment.getStatus()) {
            case FAILED -> {
                return Check.refuse("Payment " + id + " failed, so no money was taken and there is nothing to refund."
                        + " If the amount left the customer's account anyway, the bank reverses it automatically"
                        + " (help centre: Failed payments).");
            }
            case PENDING -> {
                return Check.refuse("Payment " + id + " is still being processed. A refund can only be requested"
                        + " once it is captured; if it fails, no money is taken.");
            }
            case REFUNDED -> {
                return Check.refuse("Payment " + id + " has already been refunded in full ("
                        + Money.format(payment.getRefundedMinor(), payment.getCurrency()) + ").");
            }
            default -> {
                // CAPTURED or PARTIALLY_REFUNDED: go on
            }
        }
        Instant deadline = deadline(payment);
        if (clock.instant().isAfter(deadline)) {
            return Check.refuse("Payment " + id + " was made on " + ShopTime.date(payment.getCreatedAt())
                    + ". Refunds must be requested within " + window.toDays() + " days, and that window closed on "
                    + ShopTime.date(deadline) + ", so the assistant cannot raise one. The customer can still contact"
                    + " support (help centre: Contact us).");
        }
        if (pending != null) {
            return Check.refuse("Refund request " + pending.getReference() + " for "
                    + Money.format(pending.getAmountMinor(), pending.getCurrency()) + " on payment " + id
                    + " is already waiting for a staff decision.");
        }
        long refundable = payment.refundableMinor();
        long amount = requestedMinor == null ? refundable : requestedMinor;
        if (amount <= 0) {
            return Check.refuse("The refund amount must be more than zero.");
        }
        if (amount > refundable) {
            return Check.refuse("The most that can be refunded on payment " + id + " is "
                    + Money.format(refundable, payment.getCurrency()) + ".");
        }
        return new Check(true, amount, "Allowed");
    }

    public Instant deadline(Payment payment) {
        return payment.getCreatedAt().plus(window);
    }

    public long windowDays() {
        return window.toDays();
    }
}
