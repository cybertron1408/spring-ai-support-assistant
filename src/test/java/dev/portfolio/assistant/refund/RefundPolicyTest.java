package dev.portfolio.assistant.refund;

import static org.assertj.core.api.Assertions.assertThat;

import dev.portfolio.assistant.payment.Payment;
import dev.portfolio.assistant.payment.PaymentMethod;
import dev.portfolio.assistant.payment.PaymentStatus;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class RefundPolicyTest {

    private static final Instant NOW = Instant.parse("2026-12-14T06:30:00Z");

    private final RefundPolicy policy = new RefundPolicy(Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofDays(30));

    private static Payment payment(PaymentStatus status, Duration age) {
        return new Payment("PAY-1", "CUS-1", "ORD-1", "Lamp", 1_000_00, "INR", PaymentMethod.UPI, status, null,
                NOW.minus(age));
    }

    @Test
    void allowsTheWholeRemainingAmountByDefault() {
        Payment partly = payment(PaymentStatus.CAPTURED, Duration.ofDays(2)).withRefunded(400_00);
        assertThat(policy.check(partly, null, null)).isEqualTo(new RefundPolicy.Check(true, 600_00, "Allowed"));
        assertThat(policy.check(partly, 100_00L, null).amountMinor()).isEqualTo(100_00);
    }

    @Test
    void refusesPaymentsThatHoldNoMoney() {
        assertThat(policy.check(payment(PaymentStatus.FAILED, Duration.ofDays(1)), null, null).reason())
            .contains("failed", "reverses it automatically");
        assertThat(policy.check(payment(PaymentStatus.PENDING, Duration.ofMinutes(5)), null, null).reason())
            .contains("still being processed");
        Payment refunded = payment(PaymentStatus.CAPTURED, Duration.ofDays(1)).withRefunded(1_000_00);
        assertThat(policy.check(refunded, null, null).reason()).contains("already been refunded in full (₹1,000.00)");
    }

    @Test
    void theWindowIsThirtyDaysToTheMinute() {
        assertThat(policy.check(payment(PaymentStatus.CAPTURED, Duration.ofDays(30)), null, null).allowed()).isTrue();
        var late = policy.check(payment(PaymentStatus.CAPTURED, Duration.ofDays(30).plusMinutes(1)), null, null);
        assertThat(late.allowed()).isFalse();
        assertThat(late.reason()).contains("within 30 days", "closed on 14 Dec 2026");
    }

    @Test
    void refusesASecondOpenRequestAndAmountsOutOfRange() {
        Payment p = payment(PaymentStatus.CAPTURED, Duration.ofDays(1));
        RefundRequest open = new RefundRequest("RR-ABC234", "PAY-1", "CUS-1", 200_00, "INR", "Broken",
                RequestedVia.ASSISTANT, null, NOW);
        assertThat(policy.check(p, null, open).reason()).contains("RR-ABC234", "already waiting");
        assertThat(policy.check(p, 0L, null).reason()).contains("more than zero");
        assertThat(policy.check(p, 1_000_01L, null).reason()).contains("most that can be refunded", "₹1,000.00");
    }
}
