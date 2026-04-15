package com.jpmc.standupbot.controller;

import com.jpmc.standupbot.model.DigestResponse;
import com.jpmc.standupbot.model.EndMeetingRequest;
import com.jpmc.standupbot.model.LiveActionItem;
import com.jpmc.standupbot.model.SpeechAnalysisRequest;
import com.jpmc.standupbot.service.StandupService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * REST API for meeting lifecycle — ending the meeting and retrieving the digest.
 */
@RestController
@RequestMapping("/api/meeting")
@RequiredArgsConstructor
public class MeetingController {

    private final StandupService standupService;

    /**
     * POST /api/meeting/end
     * Scrum master calls this to close the meeting.
     * Triggers digest and action-ticket generation; tickets are published to Kafka.
     */
    @PostMapping("/end")
    public ResponseEntity<DigestResponse> endMeeting(@Valid @RequestBody EndMeetingRequest request) {
        DigestResponse digest = standupService.endMeeting(request);
        return ResponseEntity.ok(digest);
    }

    /**
     * GET /api/meeting/{sprintId}/digest
     * Retrieve the post-meeting digest (safe to share with the whole team).
     */
    @GetMapping("/{sprintId}/digest")
    public ResponseEntity<DigestResponse> getDigest(@PathVariable String sprintId) {
        return standupService.getDigest(sprintId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    /**
     * POST /api/meeting/analyze-speech
     * Receives a short transcript fragment from the frontend (every ~8s of speech).
     * Returns detected blockers/action items; also broadcasts to /topic/live-items/{sprintId}.
     */
    @PostMapping("/analyze-speech")
    public ResponseEntity<List<LiveActionItem>> analyzeSpeech(
            @RequestBody SpeechAnalysisRequest request) {
        List<LiveActionItem> items = standupService.analyzeSpeechFragment(
                request.getSprintId(), request.getTranscript(), request.getSpeaker());
        return ResponseEntity.ok(items);
    }

    /**
     * GET /api/meeting/{sprintId}/live-items
     * Fetch the current action item board for a sprint.
     */
    @GetMapping("/{sprintId}/live-items")
    public ResponseEntity<List<LiveActionItem>> getLiveItems(@PathVariable String sprintId) {
        return ResponseEntity.ok(standupService.getLiveItems(sprintId));
    }
}
