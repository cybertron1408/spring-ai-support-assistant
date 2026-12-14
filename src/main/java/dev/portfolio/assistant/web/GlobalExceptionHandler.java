package dev.portfolio.assistant.web;

import dev.portfolio.assistant.assistant.AssistantExceptions.ConversationNotFoundException;
import dev.portfolio.assistant.assistant.AssistantExceptions.CustomerNotFoundException;
import dev.portfolio.assistant.assistant.AssistantExceptions.InvalidMessageException;
import dev.portfolio.assistant.refund.RefundExceptions.AlreadyDecidedException;
import dev.portfolio.assistant.refund.RefundExceptions.RefundRequestNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler({ CustomerNotFoundException.class, ConversationNotFoundException.class,
            RefundRequestNotFoundException.class })
    ProblemDetail notFound(RuntimeException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(InvalidMessageException.class)
    ProblemDetail badRequest(InvalidMessageException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    ProblemDetail missingHeader(MissingRequestHeaderException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                "Header " + e.getHeaderName() + " is required.");
    }

    @ExceptionHandler(AlreadyDecidedException.class)
    ProblemDetail conflict(AlreadyDecidedException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }

    /** The model server is down, the model is not pulled, or the provider refused the call. */
    @ExceptionHandler({ ResourceAccessException.class, TransientAiException.class, NonTransientAiException.class })
    ProblemDetail modelUnavailable(RuntimeException e) {
        log.warn("AI model call failed: {}", e.toString());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The AI model could not answer. Check that Ollama is running and the models are pulled "
                        + "(see the README), or that the Claude API key is set.");
        problem.setProperty("cause", abbreviate(e.getMessage()));
        return problem;
    }

    private static String abbreviate(String message) {
        if (message == null) {
            return null;
        }
        return message.length() > 300 ? message.substring(0, 300) + "…" : message;
    }
}
