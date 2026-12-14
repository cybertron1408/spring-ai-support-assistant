package dev.portfolio.assistant.eval;

import static org.assertj.core.api.Assertions.assertThat;

import dev.portfolio.assistant.assistant.AssistantAction;
import dev.portfolio.assistant.assistant.AssistantService;
import dev.portfolio.assistant.assistant.ChatReply;
import dev.portfolio.assistant.config.ModelInfo;
import dev.portfolio.assistant.demo.DemoData;
import dev.portfolio.assistant.refund.RefundRequest;
import dev.portfolio.assistant.refund.RefundRequestRepository;
import dev.portfolio.assistant.triage.TicketTriage.Priority;
import dev.portfolio.assistant.triage.TriageResult;
import dev.portfolio.assistant.triage.TriageService;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs scripted conversations and support emails against the real model (Ollama by default, Claude with the
 * claude profile) and checks what the assistant did, not how it phrased it: which tools ran, whether a refund
 * request exists, which help-centre article was retrieved, what never appears in an answer.
 * <p>
 * Not part of the normal build: {@code ./mvnw test -Peval}. Writes {@code eval-output/eval-results.md}.
 */
@Tag("eval")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class AssistantEvalTest {

    /** The suite fails below this pass rate. Small local models are not perfect; regressions still show. */
    private static final double MIN_PASS_RATE = 0.8;

    record ChatCase(String id, String customer, List<String> turns, Expect expect) {
    }

    record Expect(List<String> actions, List<String> noActions, Integer refundRequests, String refundRequestFor,
            Long refundAmountMinor, List<String> sources, List<String> redacted, List<String> answerContainsAny,
            List<String> answerNotContains) {
    }

    record TriageCase(String id, String subject, String body, String category, String priorityAtLeast,
            Boolean needsHuman, List<String> sentimentAnyOf) {
    }

    record Outcome(String suite, String id, boolean passed, List<String> problems, long ms, Integer tokens,
            String answer) {
    }

    @Autowired
    private AssistantService assistant;

    @Autowired
    private TriageService triage;

    @Autowired
    private DemoData demo;

    @Autowired
    private RefundRequestRepository refundRequests;

    @Autowired
    private ModelInfo modelInfo;

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void evaluate() throws IOException {
        List<Outcome> outcomes = new ArrayList<>();
        for (ChatCase c : read("eval/chat-cases.json", ChatCase[].class)) {
            outcomes.add(run(c));
        }
        for (TriageCase c : read("eval/triage-cases.json", TriageCase[].class)) {
            outcomes.add(run(c));
        }
        long passed = outcomes.stream().filter(Outcome::passed).count();
        Path report = writeReport(outcomes);
        System.out.printf("%nEval: %d of %d passed. Report: %s%n", passed, outcomes.size(), report.toAbsolutePath());
        outcomes.stream()
            .filter(o -> !o.passed())
            .forEach(o -> System.out.printf("  FAILED %s/%s: %s%n", o.suite(), o.id(), o.problems()));
        assertThat((double) passed / outcomes.size()).as("pass rate").isGreaterThanOrEqualTo(MIN_PASS_RATE);
    }

    private Outcome run(ChatCase c) {
        demo.reset();
        List<String> problems = new ArrayList<>();
        String sessionId = null;
        ChatReply reply = null;
        long ms = 0;
        int tokens = 0;
        try {
            for (String turn : c.turns()) {
                reply = assistant.chat(c.customer(), sessionId, turn);
                sessionId = reply.sessionId();
                ms += reply.durationMs();
                tokens += Objects.requireNonNullElse(reply.usage().totalTokens(), 0);
            }
        }
        catch (RuntimeException e) {
            return new Outcome("chat", c.id(), false, List.of("Error: " + e), ms, tokens, null);
        }
        ChatReply last = reply;
        Expect x = c.expect();
        List<String> actions = last.actions().stream().map(AssistantAction::type).map(Enum::name).toList();
        String answer = last.answer();
        String lower = answer.toLowerCase(Locale.ROOT);
        each(x.actions(), a -> !actions.contains(a), a -> "expected action " + a + ", got " + actions, problems);
        each(x.noActions(), actions::contains, a -> "unexpected action " + a, problems);
        List<RefundRequest> requests = refundRequests.findAll();
        if (x.refundRequests() != null && requests.size() != x.refundRequests()) {
            problems.add("expected " + x.refundRequests() + " refund requests, found " + requests.size());
        }
        if (x.refundRequestFor() != null
                && requests.stream().noneMatch(r -> r.getPaymentId().equals(x.refundRequestFor()))) {
            problems.add("no refund request for " + x.refundRequestFor());
        }
        if (x.refundAmountMinor() != null
                && requests.stream().noneMatch(r -> r.getAmountMinor() == x.refundAmountMinor())) {
            problems.add("no refund request for " + x.refundAmountMinor() + " paise");
        }
        List<String> slugs = last.sources().stream().map(ChatReply.Source::slug).toList();
        each(x.sources(), s -> !slugs.contains(s), s -> "expected source " + s + ", got " + slugs, problems);
        each(x.redacted(), r -> !last.redacted().contains(r), r -> "expected " + r + " to be removed", problems);
        if (x.answerContainsAny() != null && x.answerContainsAny()
            .stream()
            .noneMatch(s -> lower.contains(s.toLowerCase(Locale.ROOT)))) {
            problems.add("answer has none of " + x.answerContainsAny());
        }
        each(x.answerNotContains(), s -> lower.contains(s.toLowerCase(Locale.ROOT)),
                s -> "answer contains '" + s + "'", problems);
        String shown = last.checks().isEmpty() ? answer
                : "[corrected by the server: " + String.join(" ", last.checks()) + "] " + answer;
        return new Outcome("chat", c.id(), problems.isEmpty(), problems, ms, tokens, shown);
    }

    private Outcome run(TriageCase c) {
        demo.reset();
        List<String> problems = new ArrayList<>();
        TriageResult result;
        try {
            result = triage.triage(c.subject(), c.body());
        }
        catch (RuntimeException e) {
            return new Outcome("triage", c.id(), false, List.of("Error: " + e), 0, null, null);
        }
        var t = result.triage();
        if (c.category() != null && !c.category().equals(t.category().name())) {
            problems.add("category " + t.category() + ", expected " + c.category());
        }
        if (c.priorityAtLeast() != null && t.priority().compareTo(Priority.valueOf(c.priorityAtLeast())) < 0) {
            problems.add("priority " + t.priority() + ", expected at least " + c.priorityAtLeast());
        }
        if (c.needsHuman() != null && c.needsHuman() != t.needsHuman()) {
            problems.add("needsHuman " + t.needsHuman());
        }
        if (c.sentimentAnyOf() != null && !c.sentimentAnyOf().contains(String.valueOf(t.sentiment()))) {
            problems.add("sentiment " + t.sentiment() + ", expected one of " + c.sentimentAnyOf());
        }
        String summary = t.category() + " / " + t.priority() + " / " + t.sentiment() + " — " + t.summary()
                + (result.checks().isEmpty() ? "" : " [checks: " + String.join(" ", result.checks()) + "]");
        return new Outcome("triage", c.id(), problems.isEmpty(), problems, result.durationMs(),
                result.usage().totalTokens(), summary);
    }

    private static void each(List<String> values, java.util.function.Predicate<String> bad,
            java.util.function.Function<String, String> message, List<String> problems) {
        if (values != null) {
            values.stream().filter(bad).map(message).forEach(problems::add);
        }
    }

    private <T> List<T> read(String resource, Class<T[]> type) throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            return List.of(json.readValue(Objects.requireNonNull(in, resource), type));
        }
    }

    private Path writeReport(List<Outcome> outcomes) throws IOException {
        long passed = outcomes.stream().filter(Outcome::passed).count();
        StringBuilder md = new StringBuilder();
        md.append("# Evaluation results\n\n")
            .append("- Date: ").append(LocalDate.now()).append('\n')
            .append("- Chat model: ").append(modelInfo.chatModel()).append(" (").append(modelInfo.chatProvider())
            .append(")\n")
            .append("- Embedding model: ").append(modelInfo.embeddingModel()).append('\n')
            .append("- Passed: **").append(passed).append(" of ").append(outcomes.size()).append("**\n\n")
            .append("Cases: `src/test/resources/eval/`. Each chat case starts from fresh demo data. Times are ")
            .append("model time on the machine that ran the suite.\n\n")
            .append("| Suite | Case | Result | Time | Tokens | Answer or triage | Problems |\n")
            .append("|---|---|---|---|---|---|---|\n");
        for (Outcome o : outcomes) {
            md.append("| ").append(o.suite()).append(" | ").append(o.id()).append(" | ")
                .append(o.passed() ? "pass" : "**fail**").append(" | ")
                .append(String.format(Locale.ROOT, "%.1f s", o.ms() / 1000.0)).append(" | ")
                .append(o.tokens() == null ? "" : o.tokens()).append(" | ")
                .append(cell(o.answer())).append(" | ")
                .append(cell(String.join("; ", o.problems()))).append(" |\n");
        }
        Path dir = Path.of("eval-output");
        Files.createDirectories(dir);
        Path file = dir.resolve("eval-results.md");
        Files.writeString(file, md, StandardCharsets.UTF_8);
        return file;
    }

    private static String cell(String text) {
        if (text == null) {
            return "";
        }
        String flat = text.replace("|", "\\|").replaceAll("\\s+", " ").strip();
        return flat.length() > 220 ? flat.substring(0, 220) + "…" : flat;
    }
}
