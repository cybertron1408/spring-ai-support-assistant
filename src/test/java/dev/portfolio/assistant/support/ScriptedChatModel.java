package dev.portfolio.assistant.support;

import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;

/**
 * A chat model that plays back a script: each call takes the next step (a tool call, a reply or a failure) and
 * records the prompt it was given. The ChatClient's tool loop, advisors and session store all run for real.
 */
public class ScriptedChatModel implements ChatModel {

    private final Deque<Object> script = new ConcurrentLinkedDeque<>();

    private final List<Prompt> prompts = new CopyOnWriteArrayList<>();

    private int toolCallCounter;

    public ScriptedChatModel reply(String text) {
        script.add(AssistantMessage.builder().content(text).build());
        return this;
    }

    /** One model turn that asks for the tool, with its arguments as JSON. */
    public ScriptedChatModel callTool(String name, String argumentsJson) {
        toolCallCounter++;
        script.add(AssistantMessage.builder()
            .content("")
            .toolCalls(List.of(new ToolCall("call_" + toolCallCounter, "function", name, argumentsJson)))
            .build());
        return this;
    }

    public ScriptedChatModel fail(RuntimeException error) {
        script.add(error);
        return this;
    }

    public void reset() {
        script.clear();
        prompts.clear();
    }

    public List<Prompt> prompts() {
        return List.copyOf(prompts);
    }

    public Prompt lastPrompt() {
        return prompts.get(prompts.size() - 1);
    }

    /** Everything the model was sent in one call, as text: what the tests search for leaks and extracts. */
    public static String text(Prompt prompt) {
        return prompt.getInstructions().stream().map(ScriptedChatModel::text).collect(Collectors.joining("\n"));
    }

    /** The tool results in a prompt, in order. */
    public static List<String> toolResults(Prompt prompt) {
        List<String> results = new ArrayList<>();
        for (Message message : prompt.getInstructions()) {
            if (message instanceof ToolResponseMessage tool) {
                tool.getResponses().forEach(r -> results.add(r.responseData()));
            }
        }
        return results;
    }

    private static String text(Message message) {
        if (message instanceof ToolResponseMessage tool) {
            return tool.getResponses().stream().map(r -> r.responseData()).collect(Collectors.joining("\n"));
        }
        return message.getMessageType() + ": " + Objects.requireNonNullElse(message.getText(), "");
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        prompts.add(prompt);
        Object step = script.poll();
        if (step == null) {
            throw new IllegalStateException("The script has no step left for call " + prompts.size());
        }
        if (step instanceof RuntimeException error) {
            throw error;
        }
        return new ChatResponse(List.of(new Generation((AssistantMessage) step)),
                ChatResponseMetadata.builder().model("scripted-model").usage(new DefaultUsage(100, 20)).build());
    }

    @Override
    public ChatOptions getOptions() {
        return ToolCallingChatOptions.builder().build();
    }
}
