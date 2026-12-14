package dev.portfolio.assistant.refund;

public final class RefundExceptions {

    private RefundExceptions() {
    }

    public static class RefundRequestNotFoundException extends RuntimeException {

        public RefundRequestNotFoundException(String reference) {
            super("No refund request " + reference);
        }
    }

    public static class AlreadyDecidedException extends RuntimeException {

        public AlreadyDecidedException(String reference, RefundStatus status) {
            super("Refund request " + reference + " was already decided: " + status);
        }
    }
}
