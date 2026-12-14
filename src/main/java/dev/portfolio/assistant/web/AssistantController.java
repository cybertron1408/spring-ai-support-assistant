package dev.portfolio.assistant.web;

import dev.portfolio.assistant.assistant.AssistantService;
import dev.portfolio.assistant.assistant.AssistantService.TranscriptEntry;
import dev.portfolio.assistant.assistant.ChatReply;
import dev.portfolio.assistant.web.Dtos.ChatRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The customer chat. {@code X-Customer-Id} stands in for the signed-in customer: in a real shop it comes from the
 * authenticated session, never from the client.
 */
@RestController
@RequestMapping("/api/assistant")
public class AssistantController {

    static final String CUSTOMER_HEADER = "X-Customer-Id";

    private final AssistantService assistant;

    public AssistantController(AssistantService assistant) {
        this.assistant = assistant;
    }

    @Operation(summary = "Send a message to the assistant; starts a conversation when sessionId is left out")
    @PostMapping("/messages")
    public ChatReply send(@Parameter(description = "The signed-in customer, e.g. CUS-1001")
    @RequestHeader(CUSTOMER_HEADER) String customerId, @Valid @RequestBody ChatRequest request) {
        return assistant.chat(customerId.strip(), request.sessionId(), request.message());
    }

    @Operation(summary = "The customer's messages and the assistant's answers in one conversation")
    @GetMapping("/sessions/{sessionId}/messages")
    public List<TranscriptEntry> transcript(@RequestHeader(CUSTOMER_HEADER) String customerId,
            @PathVariable String sessionId) {
        return assistant.transcript(customerId.strip(), sessionId);
    }
}
