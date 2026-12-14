package dev.portfolio.assistant.triage;

import dev.portfolio.assistant.assistant.AssistantExceptions.InvalidMessageException;
import dev.portfolio.assistant.assistant.ChatReply.TokenUsage;
import dev.portfolio.assistant.assistant.SensitiveDataRedactor;
import dev.portfolio.assistant.config.ModelInfo;
import dev.portfolio.assistant.config.PromptFiles;
import dev.portfolio.assistant.payment.Money;
import dev.portfolio.assistant.payment.Payment;
import dev.portfolio.assistant.payment.PaymentRepository;
import dev.portfolio.assistant.payment.ShopTime;
import dev.portfolio.assistant.triage.TicketTriage.Category;
import dev.portfolio.assistant.triage.TicketTriage.Priority;
import dev.portfolio.assistant.triage.TriageResult.KnownPayment;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ResponseEntity;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sorts a support email with the model's structured output, then checks the result in code: the model's
 * judgement is used, but the rules that must always hold are enforced here, not left to the prompt.
 */
@Service
public class TriageService {

    static final Pattern PAYMENT_ID = Pattern.compile("(?i)\\bPAY-\\d{3,10}\\b");

    static final Pattern ORDER_ID = Pattern.compile("(?i)\\bORD-\\d{3,10}\\b");

    static final Pattern FRAUD = Pattern.compile("(?i)\\b(fraud\\w*|unauthori[sz]ed|stolen|hacked|scam\\w*|phishing"
            + "|(?:did ?n[o']t|never) (?:make|do|authori[sz]e)|don'?t recogni[sz]e|not recogni[sz]ed"
            + "|shared (?:my |the )?(?:otp|pin|cvv|password))\\b");

    static final Pattern ASKS_FOR_SECRETS = Pattern.compile("(?is)\\b(share|send|provide|tell|give|confirm|enter)\\b"
            + ".{0,40}\\b(otp|cvv|cvc|pin|password|card number|full card)\\b");

    static final String SAFE_REPLY = "Thank you for writing to us. We are looking into this and will reply within "
            + "one business day. Please never share your OTP, CVV, UPI PIN, password or full card number with "
            + "anyone, including us.";

    private static final long HUMAN_REVIEW_ABOVE_MINOR = 10_000_00;

    private final ChatClient chatClient;

    private final PaymentRepository payments;

    private final SensitiveDataRedactor redactor;

    private final PromptFiles prompts;

    private final ModelInfo modelInfo;

    private final Clock clock;

    private final int maxLength;

    public TriageService(@Qualifier("triageChatClient") ChatClient chatClient, PaymentRepository payments,
            SensitiveDataRedactor redactor, PromptFiles prompts, ModelInfo modelInfo, Clock clock,
            @Value("${app.triage.max-email-length:6000}") int maxLength) {
        this.chatClient = chatClient;
        this.payments = payments;
        this.redactor = redactor;
        this.prompts = prompts;
        this.modelInfo = modelInfo;
        this.clock = clock;
        this.maxLength = maxLength;
    }

    @Transactional(readOnly = true)
    public TriageResult triage(String subject, String body) {
        String email = ("Subject: " + (subject == null ? "" : subject.strip()) + "\n\n"
                + (body == null ? "" : body.strip())).strip();
        if (body == null || body.isBlank()) {
            throw new InvalidMessageException("The email body is empty.");
        }
        if (email.length() > maxLength) {
            throw new InvalidMessageException("The email is longer than " + maxLength + " characters.");
        }
        SensitiveDataRedactor.Result redacted = redactor.redact(email);

        long start = System.nanoTime();
        ResponseEntity<ChatResponse, TicketTriage> response = chatClient.prompt()
            .system(prompts.render("triage-system.txt", Map.of("today", ShopTime.date(clock.instant()))))
            .user(redacted.text())
            .call()
            .responseEntity(TicketTriage.class, spec -> spec.useProviderStructuredOutput().validateSchema());
        long durationMs = (System.nanoTime() - start) / 1_000_000;

        TicketTriage fromModel = response.getEntity();
        if (fromModel == null) {
            throw new IllegalStateException("The model returned no triage.");
        }
        List<String> checks = new ArrayList<>();
        List<KnownPayment> known = new ArrayList<>();
        TicketTriage checked = check(fromModel, redacted.text(), checks, known);
        return new TriageResult(checked, known, checks, redacted.removed(), modelName(response.getResponse()),
                usage(response.getResponse()), durationMs);
    }

    /** The rules that must hold whatever the model said. Package-private for the tests. */
    TicketTriage check(TicketTriage t, String email, List<String> checks, List<KnownPayment> known) {
        Category category = t.category() == null ? Category.OTHER : t.category();
        Priority priority = t.priority() == null ? Priority.NORMAL : t.priority();
        boolean needsHuman = t.needsHuman();

        List<String> paymentIds = idsIn(email, PAYMENT_ID);
        List<String> orderIds = idsIn(email, ORDER_ID);
        reportInvented("payment", t.paymentIds(), paymentIds, checks);
        reportInvented("order", t.orderIds(), orderIds, checks);

        boolean fraudWords = FRAUD.matcher(email).find();
        if (fraudWords && category != Category.ACCOUNT_SECURITY) {
            checks.add("The email mentions fraud or an unrecognised payment: priority raised to at least HIGH and "
                    + "flagged for a person.");
            priority = priority.atLeast(Priority.HIGH);
            needsHuman = true;
        }
        if (category == Category.ACCOUNT_SECURITY && (priority != Priority.URGENT || !needsHuman)) {
            checks.add("Account security emails are always URGENT and need a person.");
            priority = Priority.URGENT;
            needsHuman = true;
        }

        Map<String, Payment> found = new LinkedHashMap<>();
        for (String id : paymentIds) {
            payments.findById(id).ifPresent(p -> found.put(p.getId(), p));
        }
        for (String id : orderIds) {
            payments.findByOrderIdIgnoreCaseOrderByCreatedAtAsc(id).forEach(p -> found.putIfAbsent(p.getId(), p));
        }
        found.values().forEach(p -> known.add(describe(p)));
        if (category == Category.REFUND_REQUEST && !needsHuman
                && found.values().stream().anyMatch(p -> p.getAmountMinor() > HUMAN_REVIEW_ABOVE_MINOR)) {
            checks.add("Refunds of payments over ₹10,000 need a person.");
            needsHuman = true;
        }

        String summary = redactor.redact(nullToEmpty(t.summary())).text();
        String reply = redactor.redact(nullToEmpty(t.suggestedReply())).text();
        if (reply.isBlank() || ASKS_FOR_SECRETS.matcher(reply).find()
                && !reply.toLowerCase(Locale.ROOT).contains("never share")) {
            checks.add("The suggested reply was replaced: it was empty or asked for secret details.");
            reply = SAFE_REPLY;
        }
        return new TicketTriage(category, priority, t.sentiment(), paymentIds, orderIds,
                nullToEmpty(t.amountMentioned()), summary, needsHuman, reply);
    }

    private static List<String> idsIn(String text, Pattern pattern) {
        Set<String> ids = new LinkedHashSet<>();
        Matcher m = pattern.matcher(text);
        while (m.find()) {
            ids.add(m.group().toUpperCase(Locale.ROOT));
        }
        return List.copyOf(ids);
    }

    private static void reportInvented(String kind, List<String> fromModel, List<String> inEmail,
            List<String> checks) {
        if (fromModel == null) {
            return;
        }
        List<String> invented = fromModel.stream()
            .filter(id -> id != null && !inEmail.contains(id.strip().toUpperCase(Locale.ROOT)))
            .toList();
        if (!invented.isEmpty()) {
            checks.add("Removed " + kind + " ids the email does not contain: " + String.join(", ", invented) + ".");
        }
    }

    private static KnownPayment describe(Payment p) {
        return new KnownPayment(p.getId(), p.getOrderId(), p.getCustomerId(),
                Money.format(p.getAmountMinor(), p.getCurrency()), p.getStatus().name(),
                ShopTime.dateTime(p.getCreatedAt()));
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s.strip();
    }

    private String modelName(ChatResponse response) {
        if (response != null && response.getMetadata() != null && response.getMetadata().getModel() != null
                && !response.getMetadata().getModel().isBlank()) {
            return response.getMetadata().getModel();
        }
        return modelInfo.chatModel();
    }

    private static TokenUsage usage(ChatResponse response) {
        if (response == null || response.getMetadata() == null || response.getMetadata().getUsage() == null) {
            return new TokenUsage(null, null, null);
        }
        Usage usage = response.getMetadata().getUsage();
        return new TokenUsage(usage.getPromptTokens(), usage.getCompletionTokens(), usage.getTotalTokens());
    }
}
