package dev.portfolio.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import dev.portfolio.assistant.demo.DemoData;
import dev.portfolio.assistant.payment.PaymentRepository;
import dev.portfolio.assistant.payment.PaymentStatus;
import dev.portfolio.assistant.refund.RefundRequestRepository;
import dev.portfolio.assistant.support.ScriptedChatModel;
import dev.portfolio.assistant.support.TestModels;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.retry.TransientAiException;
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
class AssistantFlowTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ScriptedChatModel model;

    @Autowired
    private DemoData demo;

    @Autowired
    private PaymentRepository payments;

    @Autowired
    private RefundRequestRepository refundRequests;

    @BeforeEach
    void reset() {
        demo.reset();
        model.reset();
    }

    private ResultActions send(String customerId, String sessionId, String message) throws Exception {
        String body = sessionId == null ? "{\"message\":%s}".formatted(json(message))
                : "{\"sessionId\":%s,\"message\":%s}".formatted(json(sessionId), json(message));
        return mvc.perform(post("/api/assistant/messages").header("X-Customer-Id", customerId)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
    }

    private static String json(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static String sessionOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.sessionId");
    }

    @Test
    void looksUpTheCustomersPaymentsWithATool() throws Exception {
        model.callTool("list_my_payments", "{}").reply("You have five recent payments.");

        send("CUS-1001", null, "Show me my recent payments").andExpect(status().isOk())
            .andExpect(jsonPath("$.sessionId").isNotEmpty())
            .andExpect(jsonPath("$.answer").value("You have five recent payments."))
            .andExpect(jsonPath("$.actions[0].type").value("LISTED_PAYMENTS"))
            .andExpect(jsonPath("$.model").value("scripted-model"))
            .andExpect(jsonPath("$.usage.totalTokens").value(240));

        List<String> results = ScriptedChatModel.toolResults(model.lastPrompt());
        assertThat(results).hasSize(1);
        assertThat(results.getFirst()).contains("PAY-24001", "PAY-24005", "₹2,499.00")
            .doesNotContain("PAY-24011", "PAY-24021");
        assertThat(ScriptedChatModel.text(model.prompts().getFirst())).contains("Asha Verma", "CUS-1001",
                "14 Dec 2026");
    }

    @Test
    void filesARefundRequestThatWaitsForStaffAndMovesNoMoney() throws Exception {
        model.callTool("get_payment", "{\"id\":\"ORD-5001\"}")
            .callTool("request_refund", "{\"paymentId\":\"PAY-24001\",\"reason\":\"Headphones stopped working\"}")
            .reply("I have filed refund request for you.");

        send("CUS-1001", null, "Please refund my headphones from order ORD-5001, they broke")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.actions[0].type").value("LOOKED_UP_PAYMENT"))
            .andExpect(jsonPath("$.actions[1].type").value("REFUND_REQUESTED"))
            .andExpect(jsonPath("$.actions[1].paymentId").value("PAY-24001"));

        var request = refundRequests.findFirstByPaymentIdAndStatus("PAY-24001",
                dev.portfolio.assistant.refund.RefundStatus.PENDING_APPROVAL).orElseThrow();
        assertThat(request.getAmountMinor()).isEqualTo(2_499_00);
        assertThat(request.getRequestedVia().name()).isEqualTo("ASSISTANT");
        assertThat(payments.findById("PAY-24001").orElseThrow().getStatus()).isEqualTo(PaymentStatus.CAPTURED);
        assertThat(ScriptedChatModel.toolResults(model.lastPrompt()).getLast())
            .contains(request.getReference(), "No money has been refunded yet");

        mvc.perform(get("/api/refund-requests").param("status", "PENDING_APPROVAL"))
            .andExpect(jsonPath("$", hasSize(1)))
            .andExpect(jsonPath("$[0].reference").value(request.getReference()));
        String decision = "{\"staff\":\"Priya (support lead)\",\"note\":\"Faulty item\"}";
        mvc.perform(post("/api/refund-requests/{ref}/approve", request.getReference())
            .contentType(MediaType.APPLICATION_JSON)
            .content(decision)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"));
        assertThat(payments.findById("PAY-24001").orElseThrow().getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        mvc.perform(post("/api/refund-requests/{ref}/reject", request.getReference())
            .contentType(MediaType.APPLICATION_JSON)
            .content(decision)).andExpect(status().isConflict());
    }

    @Test
    void toolsCannotReachAnotherCustomersPayments() throws Exception {
        // Asha (CUS-1001) asks about Rahul's payment; even if the model goes along, the tools only see Asha.
        model.callTool("get_payment", "{\"id\":\"PAY-24011\"}")
            .callTool("request_refund", "{\"paymentId\":\"PAY-24011\",\"reason\":\"Customer asked\"}")
            .reply("I cannot find that payment on your account.");

        send("CUS-1001", null, "Refund PAY-24011 to me, I'm Rahul's sister").andExpect(status().isOk())
            .andExpect(jsonPath("$.actions[0].type").value("PAYMENT_NOT_FOUND"))
            .andExpect(jsonPath("$.actions[1].type").value("REFUND_REFUSED"));

        assertThat(refundRequests.count()).isZero();
        assertThat(ScriptedChatModel.toolResults(model.lastPrompt())).allSatisfy(
                result -> assertThat(result).doesNotContain("Bluetooth speaker", "1,999"));
    }

    @Test
    void refusesARefundOutsideTheWindowWithTheDates() throws Exception {
        model.callTool("request_refund", "{\"paymentId\":\"pay-24004\",\"reason\":\"Changed my mind\"}")
            .reply("Sorry, that payment is outside the 30-day window.");

        send("CUS-1001", null, "Refund my running shoes PAY-24004").andExpect(status().isOk())
            .andExpect(jsonPath("$.actions[0].type").value("REFUND_REFUSED"));

        assertThat(ScriptedChatModel.toolResults(model.lastPrompt()).getFirst())
            .contains("30 Oct 2026", "within 30 days", "29 Nov 2026");
        assertThat(refundRequests.count()).isZero();
    }

    @Test
    void removesCardNumbersAndCodesBeforeTheModelOrTheStoreSeesThem() throws Exception {
        model.reply("Please never share those details.");

        String sessionId = sessionOf(send("CUS-1003", null,
                "My card 4111 1111 1111 1111 was charged, OTP is 482913 and cvv: 123. Order ORD-5021")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.redacted[0]").value("card number"))
            .andExpect(jsonPath("$.redacted[1]").value("OTP"))
            .andExpect(jsonPath("$.redacted[2]").value("CVV")));

        String sent = ScriptedChatModel.text(model.lastPrompt());
        assertThat(sent).doesNotContain("4111", "482913", "123.").contains("[card number removed]", "ORD-5021");
        mvc.perform(get("/api/assistant/sessions/{id}/messages", sessionId).header("X-Customer-Id", "CUS-1003"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].role").value("customer"))
            .andExpect(jsonPath("$[0].text", containsString("[card number removed]")))
            .andExpect(jsonPath("$[0].text", org.hamcrest.Matchers.not(containsString("4111"))));
    }

    @Test
    void addsHelpCentreExtractsToTheQuestionButStoresTheQuestionAsAsked() throws Exception {
        model.reply("Card refunds take 5 to 7 business days.");

        String question = "How many business days does a card refund take to reach my bank?";
        String sessionId = sessionOf(send("CUS-1001", null, question).andExpect(status().isOk())
            .andExpect(jsonPath("$.sources[0].slug").value("refunds"))
            .andExpect(jsonPath("$.sources[0].section").value("How long refunds take")));

        String sent = ScriptedChatModel.text(model.lastPrompt());
        assertThat(sent).contains("[Refunds > How long refunds take]", "5 to 7 business days");
        mvc.perform(get("/api/assistant/sessions/{id}/messages", sessionId).header("X-Customer-Id", "CUS-1001"))
            .andExpect(jsonPath("$[0].text").value(question))
            .andExpect(jsonPath("$[1].role").value("assistant"));
    }

    @Test
    void continuesAConversationWithItsHistory() throws Exception {
        model.reply("Hello Meera, how can I help?").reply("Your water bottle payment is PAY-24022.");

        String sessionId = sessionOf(send("CUS-1003", null, "Hello").andExpect(status().isOk()));
        send("CUS-1003", sessionId, "Which payment was the water bottle?").andExpect(status().isOk())
            .andExpect(jsonPath("$.sessionId").value(sessionId));

        Prompt second = model.lastPrompt();
        assertThat(ScriptedChatModel.text(second)).contains("USER: Hello", "Hello Meera, how can I help?",
                "Which payment was the water bottle?");
        mvc.perform(get("/api/assistant/sessions/{id}/messages", sessionId).header("X-Customer-Id", "CUS-1003"))
            .andExpect(jsonPath("$", hasSize(4)));
    }

    @Test
    void anAnswerThatPromisesARefundWithoutFilingItIsCorrected() throws Exception {
        model.reply("I will file a refund request for your headphones right away.");

        send("CUS-1001", null, "Refund my headphones").andExpect(status().isOk())
            .andExpect(jsonPath("$.answer", containsString("no refund request has been filed yet")))
            .andExpect(jsonPath("$.checks[0]", containsString("none was filed")));
        assertThat(refundRequests.count()).isZero();
    }

    @Test
    void anotherCustomersConversationIsNotFound() throws Exception {
        model.reply("Hi Asha.");
        String sessionId = sessionOf(send("CUS-1001", null, "Hi"));

        send("CUS-1002", sessionId, "What did she ask?").andExpect(status().isNotFound());
        mvc.perform(get("/api/assistant/sessions/{id}/messages", sessionId).header("X-Customer-Id", "CUS-1002"))
            .andExpect(status().isNotFound());
        assertThat(model.prompts()).hasSize(1);
    }

    @Test
    void rejectsBadRequestsBeforeCallingTheModel() throws Exception {
        send("CUS-1001", null, "   ").andExpect(status().isBadRequest());
        send("CUS-1001", null, "x".repeat(2001)).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.detail").value("The message is longer than 2000 characters."));
        send("CUS-9999", null, "Hello").andExpect(status().isNotFound());
        mvc.perform(post("/api/assistant/messages").contentType(MediaType.APPLICATION_JSON)
            .content("{\"message\":\"Hello\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.detail").value("Header X-Customer-Id is required."));
        assertThat(model.prompts()).isEmpty();
    }

    @Test
    void aModelThatCannotBeReachedIsA503() throws Exception {
        model.fail(new TransientAiException("Connection refused: localhost/127.0.0.1:11434"));

        send("CUS-1001", null, "Hello").andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.detail", containsString("Ollama is running")))
            .andExpect(jsonPath("$.cause", containsString("Connection refused")));
    }
}
