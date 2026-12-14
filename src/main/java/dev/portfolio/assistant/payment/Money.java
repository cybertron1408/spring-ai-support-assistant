package dev.portfolio.assistant.payment;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Amounts are stored in minor units (paise, cents). These helpers convert and format them. */
public final class Money {

    private Money() {
    }

    /** "₹2,499.00" for INR, with Indian digit grouping (₹1,25,000.00); "USD 1,250.00" otherwise. */
    public static String format(long minor, String currency) {
        BigDecimal value = BigDecimal.valueOf(minor, 2);
        String digits = value.abs().setScale(2, RoundingMode.UNNECESSARY).toPlainString();
        String whole = digits.substring(0, digits.indexOf('.'));
        String fraction = digits.substring(digits.indexOf('.'));
        String grouped = "INR".equals(currency) ? groupIndian(whole) : groupThousands(whole);
        String sign = minor < 0 ? "-" : "";
        return "INR".equals(currency) ? sign + "₹" + grouped + fraction : sign + currency + " " + grouped + fraction;
    }

    /** Converts an amount such as 499.5 to minor units. More than two decimals is an error, not a rounding. */
    public static long toMinor(BigDecimal amount) {
        if (amount.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("Amounts have at most two decimals: " + amount.toPlainString());
        }
        return amount.movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).longValueExact();
    }

    private static String groupThousands(String whole) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < whole.length(); i++) {
            if (i > 0 && (whole.length() - i) % 3 == 0) {
                out.append(',');
            }
            out.append(whole.charAt(i));
        }
        return out.toString();
    }

    private static String groupIndian(String whole) {
        if (whole.length() <= 3) {
            return whole;
        }
        String last3 = whole.substring(whole.length() - 3);
        String rest = whole.substring(0, whole.length() - 3);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < rest.length(); i++) {
            if (i > 0 && (rest.length() - i) % 2 == 0) {
                out.append(',');
            }
            out.append(rest.charAt(i));
        }
        return out + "," + last3;
    }
}
