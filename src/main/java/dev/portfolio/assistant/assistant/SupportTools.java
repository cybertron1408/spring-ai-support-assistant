package dev.portfolio.assistant.assistant;

import dev.portfolio.assistant.assistant.AssistantAction.Type;
import dev.portfolio.assistant.payment.Money;
import dev.portfolio.assistant.payment.Payment;
import dev.portfolio.assistant.payment.PaymentRepository;
import dev.portfolio.assistant.payment.PaymentStatus;
import dev.portfolio.assistant.payment.ShopTime;
import dev.portfolio.assistant.refund.RefundPolicy;
import dev.portfolio.assistant.refund.RefundRequest;
import dev.portfolio.assistant.refund.RefundService;
import dev.portfolio.assistant.refund.RequestedVia;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The tools the model may call. Every tool reads the customer from the {@link Turn} in the tool context, which
 * the server fills from the request: the model cannot ask about another customer's payments, whatever it is told.
 * None of the tools moves money.
 */
@Component
public class SupportTools {

    private static final Pattern PAYMENT_ID = Pattern.compile("PAY-?(\\d+)");

    private static final Pattern ORDER_ID = Pattern.compile("ORD-?(\\d+)");

    private static final Set<String> ITEM_STOP_WORDS = Set.of("the", "and", "for", "my", "payment", "order", "refund",
            "item", "one", "that", "this", "with");

    private final PaymentRepository payments;

    private final RefundService refunds;

    private final RefundPolicy policy;

    public SupportTools(PaymentRepository payments, RefundService refunds, RefundPolicy policy) {
        this.payments = payments;
        this.refunds = refunds;
        this.policy = policy;
    }

    /**
     * @param refund whether a refund can be requested, worked out by the refund policy, so the model never does
     *     the date arithmetic itself
     */
    public record PaymentSummary(String paymentId, String orderId, String item, String amount, String method,
            String status, String paidOn, String refund) {
    }

    public record PaymentDetails(String paymentId, String orderId, String item, String amount, String refundedSoFar,
            String method, String status, String failureReason, String paidOn, boolean canRequestRefund,
            String refundableAmount, String refundWindowEndsOn, String openRefundRequest, String note) {
    }

    public record PaymentList(List<PaymentSummary> payments, String next) {
    }

    public record LookupResult(boolean found, List<PaymentDetails> payments, String message) {
    }

    public record RefundResult(boolean requestCreated, String reference, String amount, String status,
            String message) {
    }

    @Tool(name = "list_my_payments", description = """
            Lists the signed-in customer's 10 most recent payments, newest first: payment ID, order ID, item, \
            amount, method, status, date, and whether a refund can be requested. Use it when the customer has not \
            given a payment or order ID, or asks about their payments in general.""")
    @Transactional(readOnly = true)
    public PaymentList listMyPayments(ToolContext toolContext) {
        Turn turn = turn(toolContext);
        List<PaymentSummary> list = payments.findTop10ByCustomerIdOrderByCreatedAtDesc(turn.customerId())
            .stream()
            .map(p -> new PaymentSummary(p.getId(), p.getOrderId(), p.getDescription(),
                    Money.format(p.getAmountMinor(), p.getCurrency()), p.getMethod().name(), p.getStatus().name(),
                    ShopTime.dateTime(p.getCreatedAt()), refundStatus(p)))
            .toList();
        turn.record(new AssistantAction(Type.LISTED_PAYMENTS, null, null, "Listed " + list.size() + " payments"));
        return new PaymentList(list, "If the customer asked for a refund of one of these, call request_refund with "
                + "its paymentId now. To check whether a refund is possible first, call get_payment.");
    }

    @Tool(name = "get_payment", description = """
            Looks up the signed-in customer's payment by payment ID (like PAY-24001), order ID (like ORD-5001) \
            or words from the item's name (like water bottle). \
            Returns its status, amount, failure reason, date, whether a refund can be requested and for how much, \
            and any refund request already waiting. An order ID can return more than one payment.""")
    @Transactional(readOnly = true)
    public LookupResult getPayment(
            @ToolParam(description = "A payment ID such as PAY-24001, an order ID such as ORD-5001, or the item's"
                    + " name") String id,
            ToolContext toolContext) {
        Turn turn = turn(toolContext);
        String key = id == null ? "" : id.strip().toUpperCase(Locale.ROOT).replace(" ", "");
        List<Payment> found = find(key, turn.customerId());
        if (found.isEmpty() && id != null) {
            found = findByItem(id, turn.customerId());
        }
        if (found.isEmpty()) {
            turn.record(new AssistantAction(Type.PAYMENT_NOT_FOUND, null, null, "No payment " + id));
            return new LookupResult(false, List.of(), "No payment or order " + id + " was found on this customer's"
                    + " account. Ask the customer to check the ID, or call list_my_payments.");
        }
        List<PaymentDetails> details = found.stream().map(this::details).toList();
        found.forEach(p -> turn.record(new AssistantAction(Type.LOOKED_UP_PAYMENT, p.getId(), null,
                "Looked up " + p.getId() + " (" + p.getStatus() + ")")));
        return new LookupResult(true, details, describe(key, found) + " " + nextStep(found, details));
    }

    @Tool(name = "request_refund", description = """
            Raises a refund request for one of the signed-in customer's payments. It does not refund any money: \
            a member of staff reviews the request and approves or rejects it. Only call it when the customer has \
            asked for their money back for a specific payment. If it refuses, tell the customer the reason it gives.""")
    public RefundResult requestRefund(
            @ToolParam(description = "The payment ID, such as PAY-24001") String paymentId,
            @ToolParam(description = "The amount to refund, such as 499.00. Leave it out to refund everything that"
                    + " is left on the payment.", required = false) String amount,
            @ToolParam(description = "The customer's reason, in a few words") String reason,
            ToolContext toolContext) {
        Turn turn = turn(toolContext);
        String id = paymentId == null ? "" : paymentId.strip().toUpperCase(Locale.ROOT);
        Matcher pay = PAYMENT_ID.matcher(id);
        if (!pay.matches()) {
            turn.record(new AssistantAction(Type.REFUND_REFUSED, null, null, "Not a payment ID: " + paymentId));
            return new RefundResult(false, null, null, "NOT_CREATED",
                    paymentId + " is not a payment ID. Payment IDs look like PAY-24001; use get_payment with an"
                            + " order ID to find the payment first.");
        }
        id = "PAY-" + pay.group(1);
        BigDecimal requested;
        try {
            requested = parseAmount(amount);
        }
        catch (NumberFormatException e) {
            turn.record(new AssistantAction(Type.REFUND_REFUSED, id, null, "Unreadable amount: " + amount));
            return new RefundResult(false, null, null, "NOT_CREATED",
                    "The amount '" + amount + "' could not be read. Use a number such as 499.00.");
        }
        RefundService.Outcome outcome = refunds.requestRefund(turn.customerId(), id, requested, reason,
                RequestedVia.ASSISTANT, turn.sessionId());
        if (!outcome.created()) {
            turn.record(new AssistantAction(Type.REFUND_REFUSED, id, null, outcome.message()));
            return new RefundResult(false, null, null, "NOT_CREATED", outcome.message());
        }
        RefundRequest request = outcome.request();
        String formatted = Money.format(request.getAmountMinor(), request.getCurrency());
        turn.record(new AssistantAction(Type.REFUND_REQUESTED, id, request.getReference(),
                "Refund request " + request.getReference() + " for " + formatted + " is waiting for staff approval"));
        return new RefundResult(true, request.getReference(), formatted, request.getStatus().name(),
                outcome.message());
    }

    private List<Payment> find(String key, String customerId) {
        Matcher pay = PAYMENT_ID.matcher(key);
        if (pay.matches()) {
            return payments.findByIdIgnoreCaseAndCustomerId("PAY-" + pay.group(1), customerId).stream().toList();
        }
        Matcher order = ORDER_ID.matcher(key);
        if (order.matches()) {
            return payments.findByOrderIdIgnoreCaseAndCustomerIdOrderByCreatedAtAsc("ORD-" + order.group(1),
                    customerId);
        }
        if (key.matches("\\d+")) {
            List<Payment> byPayment = find("PAY-" + key, customerId);
            return byPayment.isEmpty() ? find("ORD-" + key, customerId) : byPayment;
        }
        return List.of();
    }

    /** Words of an item name, for a model that passes "water bottle" instead of an ID. Best matches only. */
    private List<Payment> findByItem(String text, String customerId) {
        List<String> words = Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^a-z]+"))
            .filter(w -> w.length() > 2 && !ITEM_STOP_WORDS.contains(w))
            .map(w -> w.endsWith("s") && w.length() > 4 ? w.substring(0, w.length() - 1) : w)
            .toList();
        if (words.isEmpty()) {
            return List.of();
        }
        Map<Payment, Long> scores = new LinkedHashMap<>();
        for (Payment p : payments.findByCustomerIdOrderByCreatedAtDesc(customerId)) {
            String item = p.getDescription().toLowerCase(Locale.ROOT);
            long score = words.stream().filter(item::contains).count();
            if (score > 0) {
                scores.put(p, score);
            }
        }
        long best = scores.values().stream().mapToLong(Long::longValue).max().orElse(0);
        return scores.entrySet().stream().filter(e -> e.getValue() == best).map(Map.Entry::getKey).toList();
    }

    /**
     * Says what to do next. Small models often announce a refund and then stop; naming the exact call in the tool
     * result makes them follow through.
     */
    private static String nextStep(List<Payment> found, List<PaymentDetails> details) {
        List<String> refundable = details.stream()
            .filter(PaymentDetails::canRequestRefund)
            .map(PaymentDetails::paymentId)
            .toList();
        if (refundable.isEmpty()) {
            return "No refund can be requested here: if the customer asked for one, explain why using the note.";
        }
        List<String> duplicates = duplicates(found).stream().map(Payment::getId).filter(refundable::contains).toList();
        if (!duplicates.isEmpty()) {
            return "If the customer asked for the duplicate charge to be refunded, call request_refund with paymentId "
                    + duplicates.getLast() + " now.";
        }
        if (refundable.size() == 1) {
            return "If the customer asked for a refund, call request_refund with paymentId " + refundable.getFirst()
                    + " now.";
        }
        return "If the customer asked for a refund, call request_refund now with the paymentId they mean (one of "
                + String.join(", ", refundable) + "), or ask which one if it is not clear.";
    }

    private String refundStatus(Payment p) {
        RefundPolicy.Check check = policy.check(p, null, refunds.pendingFor(p.getId()));
        if (!check.allowed()) {
            return "Not possible. " + check.reason();
        }
        return "Possible: up to " + Money.format(check.amountMinor(), p.getCurrency()) + ", until "
                + ShopTime.date(policy.deadline(p)) + ".";
    }

    private PaymentDetails details(Payment p) {
        RefundRequest open = refunds.pendingFor(p.getId());
        RefundPolicy.Check check = policy.check(p, null, open);
        return new PaymentDetails(p.getId(), p.getOrderId(), p.getDescription(),
                Money.format(p.getAmountMinor(), p.getCurrency()), Money.format(p.getRefundedMinor(), p.getCurrency()),
                p.getMethod().name(), p.getStatus().name(), p.getFailureReason(), ShopTime.dateTime(p.getCreatedAt()),
                check.allowed(), Money.format(check.allowed() ? check.amountMinor() : 0, p.getCurrency()),
                p.getStatus().holdsMoney() ? ShopTime.date(policy.deadline(p)) : null,
                open == null ? null : open.getReference() + " for " + Money.format(open.getAmountMinor(),
                        open.getCurrency()) + ", waiting for staff approval",
                check.allowed() ? null : check.reason());
    }

    /**
     * A plain-language note on what was found. It flags a likely duplicate so the model does not have to work it
     * out.
     */
    private static String describe(String key, List<Payment> found) {
        if (found.size() == 1) {
            return "Found payment " + found.getFirst().getId() + ".";
        }
        List<String> notes = new ArrayList<>();
        notes.add(found.size() + " payments were found for " + key + ".");
        List<Payment> duplicates = duplicates(found);
        if (!duplicates.isEmpty()) {
            notes.add("They are for the same amount on the same order: " + found.stream()
                .filter(p -> !duplicates.contains(p) && p.getStatus() != PaymentStatus.FAILED)
                .findFirst()
                .map(Payment::getId)
                .orElse("the first")
                    + " is the original, and the later ones ("
                    + String.join(", ", duplicates.stream().map(Payment::getId).toList()) + ") look like duplicates.");
        }
        return String.join(" ", notes);
    }

    /** Later completed payments of the same amount on the same order as an earlier one. Oldest first. */
    private static List<Payment> duplicates(List<Payment> found) {
        List<Payment> completed = found.stream()
            .filter(p -> p.getStatus() != PaymentStatus.FAILED && p.getStatus() != PaymentStatus.PENDING)
            .sorted(Comparator.comparing(Payment::getCreatedAt))
            .toList();
        List<Payment> duplicates = new ArrayList<>();
        for (int i = 1; i < completed.size(); i++) {
            Payment p = completed.get(i);
            boolean repeat = completed.subList(0, i)
                .stream()
                .anyMatch(q -> q.getOrderId().equals(p.getOrderId()) && q.getAmountMinor() == p.getAmountMinor());
            if (repeat) {
                duplicates.add(p);
            }
        }
        return duplicates;
    }

    static BigDecimal parseAmount(String amount) {
        if (amount == null || amount.isBlank() || amount.strip().equalsIgnoreCase("null")) {
            return null;
        }
        String cleaned = amount.replaceAll("(?i)inr|rs\\.?|₹|,|\\s", "");
        return new BigDecimal(cleaned);
    }

    private static Turn turn(ToolContext toolContext) {
        Object turn = toolContext.getContext().get(Turn.CONTEXT_KEY);
        if (!(turn instanceof Turn t)) {
            throw new IllegalStateException("The support tools need a Turn in the tool context");
        }
        return t;
    }
}
