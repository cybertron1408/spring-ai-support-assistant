package dev.portfolio.assistant.payment;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** The shop is in India: dates shown to customers are in IST. */
public final class ShopTime {

    public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH);

    private ShopTime() {
    }

    public static String date(Instant instant) {
        return DATE.format(instant.atZone(ZONE));
    }

    public static String dateTime(Instant instant) {
        return DATE_TIME.format(instant.atZone(ZONE)) + " IST";
    }
}
