package dev.portfolio.assistant.assistant;

/**
 * Something a tool did during a turn. Returned to the caller, so the UI shows what happened, not what the model
 * says happened.
 */
public record AssistantAction(Type type, String paymentId, String reference, String summary) {

    public enum Type {
        LISTED_PAYMENTS, LOOKED_UP_PAYMENT, PAYMENT_NOT_FOUND, REFUND_REQUESTED, REFUND_REFUSED
    }
}
