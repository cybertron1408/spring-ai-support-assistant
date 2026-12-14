package dev.portfolio.assistant.triage;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import java.util.List;

/** What the model reads out of a support email. Its JSON schema is sent to the model as the output format. */
public record TicketTriage(
        @JsonPropertyDescription("The main problem") Category category,
        @JsonPropertyDescription("How fast the team should pick it up") Priority priority,
        @JsonPropertyDescription("The customer's tone") Sentiment sentiment,
        @JsonPropertyDescription("Payment ids written in the email, like PAY-12345") List<String> paymentIds,
        @JsonPropertyDescription("Order ids written in the email, like ORD-1234") List<String> orderIds,
        @JsonPropertyDescription("An amount written in the email, or an empty string") String amountMentioned,
        @JsonPropertyDescription("One sentence for the support team") String summary,
        @JsonPropertyDescription("Whether a person must act on it") boolean needsHuman,
        @JsonPropertyDescription("Two or three sentences the team could send first") String suggestedReply) {

    public enum Category {
        REFUND_REQUEST, FAILED_PAYMENT, DUPLICATE_CHARGE, PENDING_PAYMENT, ACCOUNT_SECURITY, INVOICE, OTHER
    }

    public enum Priority {
        LOW, NORMAL, HIGH, URGENT;

        Priority atLeast(Priority other) {
            return compareTo(other) >= 0 ? this : other;
        }
    }

    public enum Sentiment {
        CALM, CONFUSED, FRUSTRATED, ANGRY
    }
}
