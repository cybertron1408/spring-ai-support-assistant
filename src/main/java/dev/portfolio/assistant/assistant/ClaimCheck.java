package dev.portfolio.assistant.assistant;

import dev.portfolio.assistant.assistant.AssistantAction.Type;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks what the answer says against what the tools did in this turn. The server knows whether a refund request
 * was filed; the customer must not be told otherwise. Small models sometimes announce a refund and then stop, or
 * repeat a reference they never received.
 */
final class ClaimCheck {

    static final Pattern REFERENCE = Pattern.compile("\\bRR-[A-Z0-9]{6}\\b");

    /** "I will file a refund request", "let me raise the refund", "I'll submit a refund". */
    static final Pattern PROMISED = Pattern.compile("(?i)\\b(?:i will|i['’]ll|let me|i am going to|i['’]m going to)"
            + "\\s+(?:now\\s+|go ahead and\\s+)?"
            + "(?:file|raise|submit|request|create|process|initiate|start)\\b[^.!?]{0,60}\\brefund");

    /** "Your refund request has been filed", "I have raised a refund". */
    static final Pattern CLAIMED = Pattern.compile("(?i)\\brefund(?: request)?\\b[^.!?]{0,40}"
            + "\\b(?:has been|was|is now)\\s+(?:filed|raised|submitted|created|initiated)\\b"
            + "|\\bi(?: have|['’]ve)\\s+(?:filed|raised|submitted|created|initiated)\\b[^.!?]{0,40}\\brefund");

    static final String NOT_FILED = "To be clear: no refund request has been filed yet. Reply \"yes, please file "
            + "it\" and I will raise it.";

    record Result(String answer, List<String> notes) {
    }

    private ClaimCheck() {
    }

    /**
     * @param knownReference whether a reference belongs to this customer (it may come from an earlier turn)
     */
    static Result check(String answer, List<AssistantAction> actions, Predicate<String> knownReference) {
        List<String> notes = new ArrayList<>();
        Set<String> filedNow = new LinkedHashSet<>();
        actions.stream().filter(a -> a.type() == Type.REFUND_REQUESTED).forEach(a -> filedNow.add(a.reference()));

        String checked = answer;
        Matcher refs = REFERENCE.matcher(answer);
        Set<String> invented = new LinkedHashSet<>();
        while (refs.find()) {
            String ref = refs.group();
            if (!filedNow.contains(ref) && !knownReference.test(ref)) {
                invented.add(ref);
            }
        }
        for (String ref : invented) {
            checked = checked.replace(ref, "[unknown reference]");
            notes.add("The answer quoted " + ref + ", which does not exist for this customer.");
        }
        boolean mentionsFiling = PROMISED.matcher(checked).find() || CLAIMED.matcher(checked).find();
        if (mentionsFiling && filedNow.isEmpty()
                && actions.stream().noneMatch(a -> a.type() == Type.REFUND_REFUSED)) {
            checked = checked + "\n\n" + NOT_FILED;
            notes.add("The answer spoke of filing a refund request, but none was filed.");
        }
        return new Result(checked, notes);
    }
}
