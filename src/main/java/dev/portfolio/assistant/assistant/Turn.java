package dev.portfolio.assistant.assistant;

import dev.portfolio.assistant.helpcentre.HelpMatch;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * One customer message and everything that happens while answering it. It travels to the tools in the tool
 * context and to the help-centre advisor in the advisor context. The customer id comes from the request, never
 * from the model, so the tools only ever see this customer's data.
 */
public final class Turn {

    /** Key of this object in the tool context and the advisor context. */
    public static final String CONTEXT_KEY = "support_turn";

    private final String customerId;

    private final String sessionId;

    private final List<AssistantAction> actions = new CopyOnWriteArrayList<>();

    private String helpQuery;

    private List<HelpMatch> helpMatches = List.of();

    public Turn(String customerId, String sessionId) {
        this.customerId = customerId;
        this.sessionId = sessionId;
    }

    public String customerId() {
        return customerId;
    }

    public String sessionId() {
        return sessionId;
    }

    public void record(AssistantAction action) {
        actions.add(action);
    }

    public List<AssistantAction> actions() {
        return List.copyOf(actions);
    }

    /**
     * The help-centre search runs on every round of the tool loop, but the question does not change within a
     * turn, so it is searched once.
     */
    public synchronized List<HelpMatch> helpMatches(String question, Function<String, List<HelpMatch>> search) {
        if (!question.equals(helpQuery)) {
            helpMatches = List.copyOf(search.apply(question));
            helpQuery = question;
        }
        return helpMatches;
    }

    public synchronized List<HelpMatch> helpMatches() {
        return helpMatches;
    }
}
