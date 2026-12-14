package dev.portfolio.assistant.refund;

import dev.portfolio.assistant.payment.Money;
import dev.portfolio.assistant.payment.Payment;
import dev.portfolio.assistant.payment.PaymentRepository;
import dev.portfolio.assistant.refund.RefundExceptions.RefundRequestNotFoundException;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RefundService {

    private static final Logger log = LoggerFactory.getLogger(RefundService.class);

    /** No 0/O or 1/I: references get read out over the phone. */
    private static final String REFERENCE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final SecureRandom random = new SecureRandom();

    private final PaymentRepository payments;

    private final RefundRequestRepository requests;

    private final RefundPolicy policy;

    private final Clock clock;

    public RefundService(PaymentRepository payments, RefundRequestRepository requests, RefundPolicy policy,
            Clock clock) {
        this.payments = payments;
        this.requests = requests;
        this.policy = policy;
        this.clock = clock;
    }

    public record Outcome(boolean created, RefundRequest request, String message) {
    }

    /**
     * Raises a refund request that waits for a person. The payment row is locked for the transaction, so two
     * requests for the same payment at the same moment cannot both pass the "nothing pending yet" check.
     */
    @Transactional
    public Outcome requestRefund(String customerId, String paymentId, BigDecimal amount, String reason,
            RequestedVia via, String sessionId) {
        Payment payment = payments.lockById(paymentId.strip().toUpperCase(Locale.ROOT))
            .filter(p -> p.getCustomerId().equals(customerId))
            .orElse(null);
        if (payment == null) {
            return new Outcome(false, null, "There is no payment " + paymentId + " on this customer's account.");
        }
        Long requestedMinor;
        try {
            requestedMinor = amount == null ? null : Money.toMinor(amount);
        }
        catch (IllegalArgumentException | ArithmeticException e) {
            return new Outcome(false, null, "The amount " + amount.toPlainString() + " is not a valid amount.");
        }
        RefundRequest pending = requests.findFirstByPaymentIdAndStatus(payment.getId(), RefundStatus.PENDING_APPROVAL)
            .orElse(null);
        RefundPolicy.Check check = policy.check(payment, requestedMinor, pending);
        if (!check.allowed()) {
            log.info("Refund request refused for {} ({}): {}", payment.getId(), customerId, check.reason());
            return new Outcome(false, null, check.reason());
        }
        String cleanReason = reason == null || reason.isBlank() ? "Not given" : reason.strip();
        RefundRequest request = requests.save(new RefundRequest(newReference(), payment.getId(), customerId,
                check.amountMinor(), payment.getCurrency(), truncate(cleanReason, 500), via, sessionId,
                clock.instant()));
        log.info("Refund request {} raised for {} {} via {}", request.getReference(), payment.getId(),
                Money.format(request.getAmountMinor(), request.getCurrency()), via);
        return new Outcome(true, request, "Refund request " + request.getReference() + " for "
                + Money.format(request.getAmountMinor(), request.getCurrency())
                + " is waiting for a staff member to approve it. No money has been refunded yet.");
    }

    /** Approves a request and records the refund on the payment. A real system calls the gateway here. */
    @Transactional
    public RefundRequest approve(String reference, String staff, String note) {
        RefundRequest request = byReference(reference);
        Payment payment = payments.lockById(request.getPaymentId()).orElseThrow();
        request.decide(RefundStatus.APPROVED, staff, note, clock.instant());
        payment.recordRefund(request.getAmountMinor());
        log.info("Refund request {} approved by {}", reference, staff);
        return request;
    }

    @Transactional
    public RefundRequest reject(String reference, String staff, String note) {
        RefundRequest request = byReference(reference);
        request.decide(RefundStatus.REJECTED, staff, note, clock.instant());
        log.info("Refund request {} rejected by {}", reference, staff);
        return request;
    }

    @Transactional(readOnly = true)
    public List<RefundRequest> list(RefundStatus status) {
        return status == null ? requests.findAllByOrderByCreatedAtDesc()
                : requests.findByStatusOrderByCreatedAtAsc(status);
    }

    @Transactional(readOnly = true)
    public RefundRequest pendingFor(String paymentId) {
        return requests.findFirstByPaymentIdAndStatus(paymentId, RefundStatus.PENDING_APPROVAL).orElse(null);
    }

    private RefundRequest byReference(String reference) {
        return requests.findByReference(reference.trim().toUpperCase())
            .orElseThrow(() -> new RefundRequestNotFoundException(reference));
    }

    private String newReference() {
        StringBuilder reference = new StringBuilder("RR-");
        for (int i = 0; i < 6; i++) {
            reference.append(REFERENCE_ALPHABET.charAt(random.nextInt(REFERENCE_ALPHABET.length())));
        }
        return reference.toString();
    }

    private static String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }
}
