package dev.portfolio.assistant.assistant;

public final class AssistantExceptions {

    private AssistantExceptions() {
    }

    public static class CustomerNotFoundException extends RuntimeException {

        public CustomerNotFoundException(String customerId) {
            super("No customer " + customerId);
        }
    }

    /** Also thrown for a conversation that belongs to another customer: its existence is not revealed. */
    public static class ConversationNotFoundException extends RuntimeException {

        public ConversationNotFoundException(String sessionId) {
            super("No conversation " + sessionId + " for this customer");
        }
    }

    public static class InvalidMessageException extends RuntimeException {

        public InvalidMessageException(String message) {
            super(message);
        }
    }
}
