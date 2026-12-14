package dev.portfolio.assistant.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SensitiveDataRedactorTest {

    private final SensitiveDataRedactor redactor = new SensitiveDataRedactor();

    @Test
    void removesCardNumbersThatPassTheLuhnCheck() {
        var result = redactor.redact("Card 4111 1111 1111 1111 and 5500-0000-0000-0004 were both charged");
        assertThat(result.text()).isEqualTo(
                "Card [card number removed] and [card number removed] were both charged");
        assertThat(result.removed()).containsExactly("card number");
    }

    @Test
    void keepsLongNumbersThatAreNotCards() {
        String text = "My UTR is 1234567890123456 and the phone is 9876543210, payment PAY-24001";
        var result = redactor.redact(text);
        assertThat(result.text()).isEqualTo(text);
        assertThat(result.changed()).isFalse();
    }

    @Test
    void removesCodesAfterTheirLabel() {
        var result = redactor.redact("OTP is 482913, CVV: 123, UPI PIN 4321 and password = hunter2!");
        assertThat(result.text()).doesNotContain("482913", "123", "4321", "hunter2");
        assertThat(result.removed()).containsExactly("OTP", "CVV", "PIN", "password");
    }

    @Test
    void removesACodeThatIsNotNextToItsLabel() {
        var result = redactor.redact("They asked for my OTP to process a refund. I gave it to them: 845512.");
        assertThat(result.text()).doesNotContain("845512").contains("[number removed]");
        assertThat(result.removed()).containsExactly("possible OTP or PIN");
    }

    @Test
    void keepsIdsAmountsAndDatesInMessagesAboutCodes() {
        String text = "My OTP never came for PAY-24001 (ORD-5001) of Rs 2499 on 12 Dec 2026, or December 12, 2026."
                + " Order total ₹1999, 4,999 rupees.";
        assertThat(redactor.redact(text).text()).isEqualTo(text);
    }

    @Test
    void luhn() {
        assertThat(SensitiveDataRedactor.luhn("4111111111111111")).isTrue();
        assertThat(SensitiveDataRedactor.luhn("4111111111111112")).isFalse();
    }
}
