package dev.portfolio.assistant.payment;

public enum PaymentStatus {
    PENDING, CAPTURED, FAILED, PARTIALLY_REFUNDED, REFUNDED;

    /** Money was taken and not all of it has been given back. */
    public boolean holdsMoney() {
        return this == CAPTURED || this == PARTIALLY_REFUNDED;
    }
}
