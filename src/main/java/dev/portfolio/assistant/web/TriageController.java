package dev.portfolio.assistant.web;

import dev.portfolio.assistant.triage.TriageResult;
import dev.portfolio.assistant.triage.TriageService;
import dev.portfolio.assistant.web.Dtos.TriageRequest;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/triage")
public class TriageController {

    private final TriageService triage;

    public TriageController(TriageService triage) {
        this.triage = triage;
    }

    @Operation(summary = "Sort a support email: category, priority, ids, summary and a first reply")
    @PostMapping
    public TriageResult triage(@Valid @RequestBody TriageRequest request) {
        return triage.triage(request.subject(), request.body());
    }
}
