package com.jpmc.standupbot.controller;

import com.jpmc.standupbot.model.*;
import com.jpmc.standupbot.service.StandupService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * REST API for the standup workflow — update submission, briefing retrieval, and ad-hoc Q&A.
 */
@RestController
@RequestMapping("/api/standup")
@RequiredArgsConstructor
public class StandupController {

    private final StandupService standupService;

    // ── Sprint registration ─────────────────────────────────────────────────

    /**
     * POST /api/standup/sprint
     * Register a sprint before team members submit updates.
     */
    @PostMapping("/sprint")
    public ResponseEntity<SprintContext> registerSprint(@Valid @RequestBody SprintContext ctx) {
        return ResponseEntity.ok(standupService.registerSprint(ctx));
    }

    /**
     * GET /api/standup/sprint/{sprintId}
     * Retrieve the registered sprint context.
     */
    @GetMapping("/sprint/{sprintId}")
    public ResponseEntity<SprintContext> getSprint(@PathVariable String sprintId) {
        return standupService.getContext(sprintId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    // ── Update submission ───────────────────────────────────────────────────

    /**
     * POST /api/standup/update
     * Submit a team member's standup update.
     * Publishes to Kafka; briefing is auto-generated when all updates are in.
     */
    @PostMapping("/update")
    public ResponseEntity<Map<String, Object>> submitUpdate(@Valid @RequestBody StandupUpdate update) {
        standupService.submitUpdate(update);
        int count = standupService.getUpdateCount(update.getSprintId());
        int total = standupService.getContext(update.getSprintId())
                .map(SprintContext::getTeamSize)
                .orElse(5);

        return ResponseEntity.ok(Map.of(
                "status", "accepted",
                "member", update.getMemberName(),
                "sprintId", update.getSprintId(),
                "updatesReceived", count,
                "updatesExpected", total,
                "allReceived", count >= total
        ));
    }

    /**
     * GET /api/standup/{sprintId}/updates
     * List all submitted updates for a sprint (scrum master view).
     */
    @GetMapping("/{sprintId}/updates")
    public ResponseEntity<List<StandupUpdate>> getUpdates(@PathVariable String sprintId) {
        return ResponseEntity.ok(standupService.getUpdates(sprintId));
    }

    // ── Briefing ────────────────────────────────────────────────────────────

    /**
     * GET /api/standup/{sprintId}/briefing
     * Retrieve the generated pre-meeting briefing (scrum master only).
     * Briefing is auto-generated when all updates are received via Kafka.
     * Call this endpoint to poll or fetch after the WebSocket push.
     */
    @GetMapping("/{sprintId}/briefing")
    public ResponseEntity<BriefingResponse> getBriefing(@PathVariable String sprintId) {
        return standupService.getBriefing(sprintId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    /**
     * POST /api/standup/{sprintId}/briefing/generate
     * Manually trigger briefing generation (e.g., if Kafka consumer has not yet fired).
     */
    @PostMapping("/{sprintId}/briefing/generate")
    public ResponseEntity<BriefingResponse> generateBriefing(@PathVariable String sprintId) {
        BriefingResponse briefing = standupService.generateBriefing(sprintId);
        return ResponseEntity.ok(briefing);
    }

    // ── During meeting: Q&A ─────────────────────────────────────────────────

    /**
     * POST /api/standup/question
     * Ask the bot a question during the standup meeting.
     * Responds with a concise 1-3 sentence answer grounded in the submitted updates.
     */
    @PostMapping("/question")
    public ResponseEntity<Map<String, String>> askQuestion(@Valid @RequestBody MeetingQuestion question) {
        String answer = standupService.answerQuestion(question);
        return ResponseEntity.ok(Map.of(
                "sprintId", question.getSprintId(),
                "question", question.getQuestion(),
                "answer", answer
        ));
    }
}
