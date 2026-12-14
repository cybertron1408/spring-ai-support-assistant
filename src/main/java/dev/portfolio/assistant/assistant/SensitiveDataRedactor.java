package dev.portfolio.assistant.assistant;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Removes card numbers, OTPs, CVVs, UPI PINs and passwords from a customer's message before it reaches the
 * model or the conversation store. Customers do paste these; nothing downstream should ever hold them.
 */
@Component
public class SensitiveDataRedactor {

    /** 13 to 19 digits, optionally grouped with spaces or dashes; kept only if the Luhn check passes. */
    private static final Pattern CARD = Pattern.compile("(?<![\\d-])(?:\\d[ -]?){12,18}\\d(?![\\d-])");

    private static final Pattern CODE = Pattern.compile(
            "(?i)\\b(otp|one[- ]time password|cvv|cvc|upi pin|m?pin)\\b"
                    + "(\\s*(?:is|was|no\\.?|number|:|=|-)?\\s*)(\\d{3,8})\\b");

    private static final Pattern PASSWORD = Pattern.compile("(?i)\\b(password)(\\s*(?:is|was|:|=)\\s*)(\\S+)");

    private static final Pattern SECRET_WORDS = Pattern.compile(
            "(?i)\\b(otp|one[- ]time password|cvv|cvc|pin|mpin|verification code)\\b");

    /** A standalone number: not part of an id (PAY-24001), a decimal or a grouped amount. */
    private static final Pattern LOOSE_CODE = Pattern.compile("(?<![\\w/₹-])(?<!\\d[.,])\\d{4,8}(?![\\w/-]|[.,]\\d)");

    private static final Pattern AMOUNT_BEFORE = Pattern.compile("(?i)(?:₹|rs\\.?|inr)\\s*$");

    private static final Pattern AMOUNT_AFTER = Pattern.compile("(?i)^\\s*(?:rs\\b|rupees|inr\\b|/-)");

    private static final Pattern MONTH_BEFORE = Pattern.compile(
            "(?i)\\b(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\.?\\s+(?:\\d{1,2},?\\s+)?$");

    public record Result(String text, List<String> removed) {

        public boolean changed() {
            return !removed.isEmpty();
        }
    }

    public Result redact(String text) {
        Set<String> removed = new LinkedHashSet<>();
        String out = replaceCards(text, removed);
        out = replaceAfterLabel(CODE, out, removed);
        out = replaceAfterLabel(PASSWORD, out, removed);
        if (SECRET_WORDS.matcher(text).find()) {
            out = replaceLooseCodes(out, removed);
        }
        return new Result(out, new ArrayList<>(removed));
    }

    /**
     * "They asked for my OTP. I gave it: 845512." The code is not next to its label, so when a message talks about
     * OTPs, PINs or CVVs, any other standalone 4 to 8 digit number goes too. Payment and order ids, amounts and
     * dates stay.
     */
    private static String replaceLooseCodes(String text, Set<String> removed) {
        Matcher m = LOOSE_CODE.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String before = text.substring(Math.max(0, m.start() - 16), m.start());
            String after = text.substring(m.end(), Math.min(text.length(), m.end() + 8));
            boolean amountOrDate = AMOUNT_BEFORE.matcher(before).find() || MONTH_BEFORE.matcher(before).find()
                    || AMOUNT_AFTER.matcher(after).find();
            if (amountOrDate) {
                m.appendReplacement(out, Matcher.quoteReplacement(m.group()));
            }
            else {
                removed.add("possible OTP or PIN");
                m.appendReplacement(out, "[number removed]");
            }
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String replaceCards(String text, Set<String> removed) {
        Matcher m = CARD.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String digits = m.group().replaceAll("[ -]", "");
            if (digits.length() >= 13 && luhn(digits)) {
                removed.add("card number");
                m.appendReplacement(out, "[card number removed]");
            }
            else {
                m.appendReplacement(out, Matcher.quoteReplacement(m.group()));
            }
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String replaceAfterLabel(Pattern pattern, String text, Set<String> removed) {
        Matcher m = pattern.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String label = m.group(1);
            String kind = label.toLowerCase(Locale.ROOT)
                .replace("one-time password", "otp")
                .replace("one time password", "otp");
            kind = switch (kind) {
                case "otp" -> "OTP";
                case "cvv", "cvc" -> "CVV";
                case "upi pin", "pin", "mpin" -> "PIN";
                default -> "password";
            };
            removed.add(kind);
            m.appendReplacement(out, Matcher.quoteReplacement(label + m.group(2) + "[" + kind + " removed]"));
        }
        m.appendTail(out);
        return out.toString();
    }

    static boolean luhn(String digits) {
        int sum = 0;
        boolean twice = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (twice) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            twice = !twice;
        }
        return sum % 10 == 0;
    }
}
