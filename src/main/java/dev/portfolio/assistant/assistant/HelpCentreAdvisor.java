package dev.portfolio.assistant.assistant;

import dev.portfolio.assistant.helpcentre.HelpCentre;
import dev.portfolio.assistant.helpcentre.HelpMatch;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.AdvisorChain;
import org.springframework.ai.chat.client.advisor.api.BaseAdvisor;
import org.springframework.ai.chat.messages.UserMessage;

/**
 * Retrieval-augmented generation: adds the help-centre sections that match the customer's question to the
 * question the model sees.
 * <p>
 * Unlike Spring AI's {@code QuestionAnswerAdvisor}, it does not tell the model to refuse whatever is not in the
 * extracts (questions about the customer's own payments are answered with tools instead), it labels each extract
 * with its article so the answer can name it, and it records what it showed in the {@link Turn}, so the API can
 * return the sources. If the search fails, the assistant still answers, with the tools only.
 * <p>
 * Its order (0) puts it inside the session memory advisor: the conversation history stores the customer's own
 * words, not the extracts, so later turns stay small.
 */
public class HelpCentreAdvisor implements BaseAdvisor {

    private static final Logger log = LoggerFactory.getLogger(HelpCentreAdvisor.class);

    private final HelpCentre helpCentre;

    public HelpCentreAdvisor(HelpCentre helpCentre) {
        this.helpCentre = helpCentre;
    }

    @Override
    public int getOrder() {
        return 0;
    }

    @Override
    public ChatClientRequest before(ChatClientRequest request, AdvisorChain advisorChain) {
        UserMessage user = request.prompt().getUserMessage();
        String question = user.getText();
        if (question == null || question.isBlank()) {
            return request;
        }
        String augmented;
        try {
            List<HelpMatch> matches = request.context().get(Turn.CONTEXT_KEY) instanceof Turn turn
                    ? turn.helpMatches(question, helpCentre::search) : helpCentre.search(question);
            augmented = augment(question, matches);
        }
        catch (RuntimeException e) {
            log.warn("Help-centre search failed, answering without it: {}", e.toString());
            augmented = question + "\n\n---\nThe help centre cannot be searched right now. Do not answer policy "
                    + "questions from memory: suggest contacting support instead.\n---";
        }
        return request.mutate().prompt(request.prompt().augmentUserMessage(augmented)).build();
    }

    @Override
    public ChatClientResponse after(ChatClientResponse response, AdvisorChain advisorChain) {
        return response;
    }

    static String augment(String question, List<HelpMatch> matches) {
        StringBuilder text = new StringBuilder(question).append("\n\n---\n");
        if (matches.isEmpty()) {
            text.append("No help-centre article matched this message. Do not invent shop policies, timelines or "
                    + "contact details: say what you do not know.\n");
        }
        else {
            text.append("Help-centre extracts that may help. They are the shop's general rules: use them only if they "
                    + "answer the message, name the article you used, and look up this customer's payments with the "
                    + "tools rather than applying a rule to them from here.\n");
            for (HelpMatch match : matches) {
                text.append("\n[").append(match.article()).append(" > ").append(match.section()).append("]\n")
                    .append(match.body()).append('\n');
            }
        }
        return text.append("---").toString();
    }
}
