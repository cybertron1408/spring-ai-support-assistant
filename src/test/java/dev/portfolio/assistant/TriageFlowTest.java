package dev.portfolio.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.portfolio.assistant.demo.DemoData;
import dev.portfolio.assistant.support.ScriptedChatModel;
import dev.portfolio.assistant.support.TestModels;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({ TestModels.Embeddings.class, TestModels.Chat.class })
class TriageFlowTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ScriptedChatModel model;

    @Autowired
    private DemoData demo;

    @BeforeEach
    void reset() {
        demo.reset();
        model.reset();
    }

    private ResultActions triage(String subject, String body) throws Exception {
        return mvc.perform(post("/api/triage").contentType(MediaType.APPLICATION_JSON)
            .content("{\"subject\":\"%s\",\"body\":\"%s\"}".formatted(subject, body)));
    }

    private static String modelOutput(String category, String priority, String paymentIds, boolean needsHuman,
            String reply) {
        return """
                {"category":"%s","priority":"%s","sentiment":"FRUSTRATED","paymentIds":[%s],"orderIds":[],\
                "amountMentioned":"₹1,999","summary":"Customer reports a problem.","needsHuman":%b,\
                "suggestedReply":"%s"}""".formatted(category, priority, paymentIds, needsHuman, reply);
    }

    @Test
    void sortsAnEmailAndChecksIdsAgainstTheTextAndTheDatabase() throws Exception {
        model.reply(modelOutput("DUPLICATE_CHARGE", "HIGH", "\"PAY-24011\", \"PAY-99999\"", false,
                "Sorry about the double charge. We are checking both payments and will reply within one day."));

        triage("Charged twice!!", "I paid for my speaker on order ord-5011 and got charged two times, PAY-24011 "
                + "and PAY-24012. Please fix this.")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.triage.category").value("DUPLICATE_CHARGE"))
            .andExpect(jsonPath("$.triage.priority").value("HIGH"))
            .andExpect(jsonPath("$.triage.paymentIds", contains("PAY-24011", "PAY-24012")))
            .andExpect(jsonPath("$.triage.orderIds", contains("ORD-5011")))
            .andExpect(jsonPath("$.checks", hasItem(containsString("PAY-99999"))))
            .andExpect(jsonPath("$.payments", hasSize(2)))
            .andExpect(jsonPath("$.payments[0].customerId").value("CUS-1002"))
            .andExpect(jsonPath("$.payments[1].status").value("CAPTURED"));

        assertThat(ScriptedChatModel.text(model.lastPrompt())).contains("Subject: Charged twice!!",
                "Never make ids up");
    }

    @Test
    void fraudWordsRaiseThePriorityWhateverTheModelSays() throws Exception {
        model.reply(modelOutput("REFUND_REQUEST", "LOW", "", false, "We will look into it."));

        triage("Payment", "There is a payment PAY-24022 I did not make. Please refund it.")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.triage.priority").value("HIGH"))
            .andExpect(jsonPath("$.triage.needsHuman").value(true))
            .andExpect(jsonPath("$.checks", hasItem(containsString("fraud"))));
    }

    @Test
    void securityEmailsAreUrgentAndRepliesNeverAskForSecrets() throws Exception {
        model.reply(modelOutput("ACCOUNT_SECURITY", "NORMAL", "", false,
                "Please send us your card number and OTP so we can check."));

        triage("Hacked?", "Someone used my card 4111-1111-1111-1111 and I shared my OTP 554433 with a caller.")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.triage.priority").value("URGENT"))
            .andExpect(jsonPath("$.triage.needsHuman").value(true))
            .andExpect(jsonPath("$.triage.suggestedReply", containsString("never share")))
            .andExpect(jsonPath("$.redacted", contains("card number", "OTP")));

        assertThat(ScriptedChatModel.text(model.lastPrompt())).doesNotContain("4111", "554433");
    }

    @Test
    void anEmptyBodyIsRejected() throws Exception {
        triage("Hello", " ").andExpect(status().isBadRequest());
        assertThat(model.prompts()).isEmpty();
    }
}
