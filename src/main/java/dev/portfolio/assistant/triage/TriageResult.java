package dev.portfolio.assistant.triage;

import dev.portfolio.assistant.assistant.ChatReply.TokenUsage;
import java.util.List;

/**
 * @param triage the model's reading of the email, after the server-side checks
 * @param payments what the database says about the payments the email names
 * @param checks the corrections the server-side checks made to the model's output
 * @param redacted kinds of sensitive data removed from the email before the model saw it
 */
public record TriageResult(TicketTriage triage, List<KnownPayment> payments, List<String> checks,
        List<String> redacted, String model, TokenUsage usage, long durationMs) {

    public record KnownPayment(String paymentId, String orderId, String customerId, String amount, String status,
            String paidOn) {
    }
}
