package dev.portfolio.assistant.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void formatsRupeesWithIndianGrouping() {
        assertThat(Money.format(2_499_00, "INR")).isEqualTo("₹2,499.00");
        assertThat(Money.format(15_000_00, "INR")).isEqualTo("₹15,000.00");
        assertThat(Money.format(1_50_000_00, "INR")).isEqualTo("₹1,50,000.00");
        assertThat(Money.format(50, "INR")).isEqualTo("₹0.50");
    }

    @Test
    void convertsToPaiseAndRejectsFractionsOfAPaisa() {
        assertThat(Money.toMinor(new BigDecimal("499.5"))).isEqualTo(49_950);
        assertThatThrownBy(() -> Money.toMinor(new BigDecimal("1.005"))).isInstanceOf(IllegalArgumentException.class);
    }
}
