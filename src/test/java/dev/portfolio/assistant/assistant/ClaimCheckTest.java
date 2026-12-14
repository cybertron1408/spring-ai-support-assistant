package dev.portfolio.assistant.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import dev.portfolio.assistant.assistant.AssistantAction.Type;
import java.util.List;
import org.junit.jupiter.api.Test;

class ClaimCheckTest {

    private static final AssistantAction FILED = new AssistantAction(Type.REFUND_REQUESTED, "PAY-1", "RR-ABC234",
            "filed");

    @Test
    void addsANoteWhenTheAnswerPromisesARefundThatWasNotFiled() {
        var result = ClaimCheck.check("Thanks! I will file a refund request for the full amount.", List.of(),
                ref -> false);
        assertThat(result.answer()).endsWith(ClaimCheck.NOT_FILED);
        assertThat(result.notes()).hasSize(1);

        assertThat(ClaimCheck.check("Your refund request has been submitted.", List.of(), ref -> false).answer())
            .endsWith(ClaimCheck.NOT_FILED);
        assertThat(ClaimCheck.check("I’ve raised a refund for you.", List.of(), ref -> false).answer())
            .endsWith(ClaimCheck.NOT_FILED);
    }

    @Test
    void leavesTheAnswerAloneWhenTheRequestWasFiledOrRefused() {
        String answer = "I have filed refund request RR-ABC234 for ₹499.00.";
        assertThat(ClaimCheck.check(answer, List.of(FILED), ref -> false).answer()).isEqualTo(answer);
        var refused = new AssistantAction(Type.REFUND_REFUSED, "PAY-1", null, "outside the window");
        assertThat(ClaimCheck.check("I tried to file a refund, but ...", List.of(refused), ref -> false).notes())
            .isEmpty();
        assertThat(ClaimCheck.check("I can request a refund if you like. Shall I?", List.of(), ref -> false).notes())
            .isEmpty();
    }

    @Test
    void hidesReferencesThatDoNotExistButKeepsEarlierOnes() {
        var result = ClaimCheck.check("Your requests RR-ZZZ999 and RR-OLD234 are waiting.", List.of(),
                ref -> ref.equals("RR-OLD234"));
        assertThat(result.answer()).contains("[unknown reference]", "RR-OLD234").doesNotContain("RR-ZZZ999");
        assertThat(result.notes()).singleElement().asString().contains("RR-ZZZ999");
    }
}
