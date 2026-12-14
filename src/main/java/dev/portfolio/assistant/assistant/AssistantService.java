package dev.portfolio.assistant.assistant;

import dev.portfolio.assistant.assistant.AssistantExceptions.ConversationNotFoundException;
import dev.portfolio.assistant.assistant.AssistantExceptions.CustomerNotFoundException;
import dev.portfolio.assistant.assistant.AssistantExceptions.InvalidMessageException;
import dev.portfolio.assistant.assistant.ChatReply.Source;
import dev.portfolio.assistant.assistant.ChatReply.TokenUsage;
import dev.portfolio.assistant.config.ModelInfo;
import dev.portfolio.assistant.config.PromptFiles;
import dev.portfolio.assistant.payment.Customer;
import dev.portfolio.assistant.payment.CustomerRepository;
import dev.portfolio.assistant.payment.ShopTime;
import dev.portfolio.assistant.refund.RefundRequestRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.session.CreateSessionRequest;
import org.springframework.ai.session.Session;
import org.springframework.ai.session.SessionAttributes;
import org.springframework.ai.session.SessionEvent;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Answers one customer message: checks and redacts it, opens or continues the customer's conversation, and runs
 * the model with the tools, the help centre and the conversation history.
 */
@Service
public class AssistantService {

    public static final String AGENT_NAME = "payments-support";

    private static final Pattern THINKING = Pattern.compile("(?s)<think>.*?</think>\\s*");

    private final ChatClient chatClient;

    private final SessionService sessions;

    private final CustomerRepository customers;

    private final RefundRequestRepository refundRequests;

    private final SensitiveDataRedactor redactor;

    private final PromptFiles prompts;

    private final ModelInfo modelInfo;

    private final Clock clock;

    private final int maxMessageLength;

    public AssistantService(@Qualifier("supportChatClient") ChatClient chatClient, SessionService sessions,
            CustomerRepository customers, RefundRequestRepository refundRequests, SensitiveDataRedactor redactor,
            PromptFiles prompts, ModelInfo modelInfo, Clock clock,
            @Value("${app.assistant.max-message-length}") int maxMessageLength) {
        this.chatClient = chatClient;
        this.sessions = sessions;
        this.customers = customers;
        this.refundRequests = refundRequests;
        this.redactor = redactor;
        this.prompts = prompts;
        this.modelInfo = modelInfo;
        this.clock = clock;
        this.maxMessageLength = maxMessageLength;
    }

    /**
     * @param sessionId the conversation to continue, or {@code null} to start one
     */
    public ChatReply chat(String customerId, String sessionId, String message) {
        Customer customer = customers.findById(customerId)
            .orElseThrow(() -> new CustomerNotFoundException(customerId));
        String text = message == null ? "" : message.strip();
        if (text.isEmpty()) {
            throw new InvalidMessageException("The message is empty.");
        }
        if (text.length() > maxMessageLength) {
            throw new InvalidMessageException("The message is longer than " + maxMessageLength + " characters.");
        }
        SensitiveDataRedactor.Result redacted = redactor.redact(text);
        String id = openSession(customerId, sessionId);
        Turn turn = new Turn(customerId, id);

        long start = System.nanoTime();
        ChatResponse response = chatClient.prompt()
            .system(systemPrompt(customer))
            .user(redacted.text())
            .advisors(SessionAdvisors.session(id))
            .advisors(a -> a.param(Turn.CONTEXT_KEY, turn))
            .toolContext(Map.of(Turn.CONTEXT_KEY, turn))
            .call()
            .chatResponse();
        long durationMs = (System.nanoTime() - start) / 1_000_000;

        String answer = response == null || response.getResult() == null ? null
                : response.getResult().getOutput().getText();
        answer = answer == null ? "" : THINKING.matcher(answer).replaceAll("").strip();
        if (answer.isEmpty()) {
            answer = "Sorry, I could not put an answer together. Please try again, or write to support@example.com.";
        }
        // The session store keeps the model's own words; the customer gets the checked answer.
        ClaimCheck.Result checked = ClaimCheck.check(answer, turn.actions(), ref -> refundRequests.findByReference(ref)
            .filter(r -> r.getCustomerId().equals(customerId))
            .isPresent());
        answer = withSafetyNotice(checked.answer(), redacted.removed());
        List<Source> sources = turn.helpMatches()
            .stream()
            .map(m -> new Source(m.article(), m.section(), m.slug(), round(m.score())))
            .toList();
        return new ChatReply(id, answer, sources, turn.actions(), checked.notes(), redacted.removed(),
                modelName(response), usage(response), durationMs);
    }

    /**
     * When details were removed from the message, the customer must be told, whatever the model wrote: this is
     * added in code, not left to the prompt.
     */
    static String withSafetyNotice(String answer, List<String> removed) {
        if (removed.isEmpty() || answer.toLowerCase(Locale.ROOT).contains("never share")) {
            return answer;
        }
        return answer + "\n\nFor your safety I removed the " + String.join(", ", removed) + " from your message. "
                + "Please never share card numbers, OTPs, CVVs, UPI PINs or passwords with anyone. Demo Shop will "
                + "never ask for them.";
    }

    /** The visible conversation: the customer's messages and the assistant's answers, oldest first. */
    public List<TranscriptEntry> transcript(String customerId, String sessionId) {
        ownedSession(customerId, sessionId);
        return sessions.getEvents(sessionId)
            .stream()
            .filter(SessionEvent::hasMessage)
            .filter(event -> !event.isSynthetic())
            .map(AssistantService::toEntry)
            .filter(Objects::nonNull)
            .toList();
    }

    public record TranscriptEntry(String role, String text, Instant at) {
    }

    private static TranscriptEntry toEntry(SessionEvent event) {
        Message message = event.getMessage();
        if (message instanceof UserMessage user) {
            return new TranscriptEntry("customer", user.getText(), event.getTimestamp());
        }
        if (message instanceof AssistantMessage assistant && !assistant.hasToolCalls()
                && assistant.getText() != null && !assistant.getText().isBlank()) {
            return new TranscriptEntry("assistant", THINKING.matcher(assistant.getText()).replaceAll("").strip(),
                    event.getTimestamp());
        }
        return null;
    }

    private String openSession(String customerId, String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return sessions.create(CreateSessionRequest.builder()
                .metadata(SessionAttributes.PRINCIPAL_NAME, customerId)
                .metadata(SessionAttributes.AGENT_NAME, AGENT_NAME)
                .build()).id();
        }
        return ownedSession(customerId, sessionId.strip()).id();
    }

    /** A conversation of another customer is reported as not found, so ids cannot be probed. */
    private Session ownedSession(String customerId, String sessionId) {
        Session session = sessions.findById(sessionId);
        if (session == null || !customerId.equals(SessionAttributes.principalName(session))) {
            throw new ConversationNotFoundException(sessionId);
        }
        return session;
    }

    private String systemPrompt(Customer customer) {
        return prompts.render("support-system.txt", Map.of("customer_name", customer.getName(), "customer_id",
                customer.getId(), "today", ShopTime.date(clock.instant())));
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

    private static double round(double score) {
        return Math.round(score * 1000) / 1000.0;
    }
}
