package com.jpmc.standupbot.service;

import com.jpmc.standupbot.model.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Core orchestrator for the standup lifecycle.
 *
 * <p>Stores updates in-memory (keyed by sprintId), coordinates with ClaudeService,
 * and uses WebSocket to push real-time events to the frontend dashboard.
 *
 * <p>For production use, replace the in-memory stores with a persistent repository
 * (e.g., JPA + PostgreSQL) and add TTL-based cleanup.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StandupService {

    private final ClaudeService claudeService;
    private final KafkaProducerService kafkaProducerService;
    private final SimpMessagingTemplate messagingTemplate;

    @Value("${standup.team-size:5}")
    private int defaultTeamSize;

    // ── In-memory stores (sprint-scoped) ────────────────────────────────────

    /** sprintId → list of submitted updates */
    private final Map<String, List<StandupUpdate>> updateStore = new ConcurrentHashMap<>();

    /** sprintId → sprint context (registered when first update arrives) */
    private final Map<String, SprintContext> contextStore = new ConcurrentHashMap<>();

    /** sprintId → latest generated briefing */
    private final Map<String, BriefingResponse> briefingStore = new ConcurrentHashMap<>();

    /** sprintId → latest generated digest */
    private final Map<String, DigestResponse> digestStore = new ConcurrentHashMap<>();

    /** sprintId → live action items detected during the meeting */
    private final Map<String, List<LiveActionItem>> liveItemStore = new ConcurrentHashMap<>();

    /** Per-sprint ticket counter for STAND-NNN IDs */
    private final Map<String, AtomicInteger> ticketCounters = new ConcurrentHashMap<>();

    // ── Sprint registration ─────────────────────────────────────────────────

    /**
     * Registers (or updates) sprint context.
     * Must be called before the first standup update is submitted for a sprint.
     */
    public SprintContext registerSprint(SprintContext ctx) {
        contextStore.put(ctx.getSprintId(), ctx);
        updateStore.putIfAbsent(ctx.getSprintId(), Collections.synchronizedList(new ArrayList<>()));
        log.info("Sprint registered: {} (day {}/{}, {} members)",
                ctx.getSprintId(), ctx.getDayNumber(), ctx.getSprintDurationDays(), ctx.getTeamSize());
        return ctx;
    }

    // ── Phase 1: BEFORE meeting ─────────────────────────────────────────────

    /**
     * Accepts a member's standup update.
     * Publishes to Kafka; the consumer triggers briefing generation once all updates are in.
     */
    public void submitUpdate(StandupUpdate update) {
        String sprintId = update.getSprintId();

        // Auto-register sprint with defaults if not pre-registered
        contextStore.putIfAbsent(sprintId, SprintContext.builder()
                .sprintId(sprintId)
                .teamSize(defaultTeamSize)
                .build());
        updateStore.putIfAbsent(sprintId, Collections.synchronizedList(new ArrayList<>()));

        List<StandupUpdate> updates = updateStore.get(sprintId);

        // Replace if the same member re-submits
        updates.removeIf(u -> u.getMemberName().equalsIgnoreCase(update.getMemberName()));
        updates.add(update);

        log.info("Update received from {} for sprint {} ({}/{} collected)",
                update.getMemberName(), sprintId, updates.size(),
                contextStore.get(sprintId).getTeamSize());

        // Publish to Kafka — triggers the consumer
        kafkaProducerService.publishStandupUpdate(update);

        // Broadcast real-time update count to the dashboard
        broadcastUpdateCount(sprintId);
    }

    /**
     * Called by the Kafka consumer once count reaches teamSize.
     * Generates briefing and broadcasts it via WebSocket.
     */
    public BriefingResponse generateBriefing(String sprintId) {
        SprintContext ctx = getContextOrThrow(sprintId);
        List<StandupUpdate> updates = getUpdatesOrThrow(sprintId);

        int teamSize = ctx.getTeamSize();
        List<String> pendingMembers = computePendingMembers(sprintId, updates);

        String briefingMarkdown = claudeService.generateBriefing(ctx, updates);
        int blockerCount = (int) updates.stream().filter(StandupUpdate::hasBlocker).count();

        BriefingResponse briefing = BriefingResponse.builder()
                .sprintId(sprintId)
                .generatedAt(Instant.now().toString())
                .briefingMarkdown(briefingMarkdown)
                .blockerCount(blockerCount)
                .allUpdatesReceived(updates.size() >= teamSize)
                .pendingMembers(pendingMembers)
                .build();

        briefingStore.put(sprintId, briefing);
        messagingTemplate.convertAndSend("/topic/briefing/" + sprintId, briefing);

        log.info("Briefing generated for sprint {} — {} blockers, all updates: {}",
                sprintId, blockerCount, briefing.isAllUpdatesReceived());
        return briefing;
    }

    public Optional<BriefingResponse> getBriefing(String sprintId) {
        return Optional.ofNullable(briefingStore.get(sprintId));
    }

    // ── Phase 2: DURING meeting ─────────────────────────────────────────────

    /**
     * Answers an ad-hoc question during the standup using existing context.
     */
    public String answerQuestion(MeetingQuestion question) {
        SprintContext ctx = getContextOrThrow(question.getSprintId());
        List<StandupUpdate> updates = updateStore.getOrDefault(question.getSprintId(), List.of());

        if (updates.isEmpty()) {
            return "No standup updates have been submitted yet for sprint " + question.getSprintId() + ".";
        }

        return claudeService.answerQuestion(ctx, updates, question.getQuestion(), question.getAskedBy());
    }

    /**
     * Analyses a speech fragment captured during the live meeting.
     * Detected blockers/action items are stored, assigned JIRA-style IDs,
     * broadcast via WebSocket, and published to Kafka.
     */
    public List<LiveActionItem> analyzeSpeechFragment(String sprintId, String transcript, String speaker) {
        SprintContext ctx = getContextOrThrow(sprintId);
        List<StandupUpdate> updates = updateStore.getOrDefault(sprintId, List.of());

        List<LiveActionItem> detected = claudeService.analyzeSpeech(ctx, updates, transcript, speaker);

        if (detected.isEmpty()) return detected;

        liveItemStore.putIfAbsent(sprintId, Collections.synchronizedList(new ArrayList<>()));
        AtomicInteger counter = ticketCounters.computeIfAbsent(sprintId, k -> new AtomicInteger(0));
        List<LiveActionItem> stored = liveItemStore.get(sprintId);

        for (LiveActionItem item : detected) {
            int num = counter.incrementAndGet();
            item.setId(sprintId + "-" + num);
            item.setTicketId(String.format("STAND-%03d", num));
            stored.add(item);
            // Publish blocker tickets to Kafka immediately
            if (item.getType() == LiveActionItem.Type.BLOCKER) {
                ActionTicket ticket = ActionTicket.builder()
                        .sprintId(sprintId)
                        .title(item.getJiraTitle())
                        .description(item.getDescription())
                        .assignee(item.getAssignee())
                        .priority(ActionTicket.Priority.HIGH)
                        .sourceType(ActionTicket.SourceType.BLOCKER)
                        .build();
                kafkaProducerService.publishActionTicket(ticket);
                log.info("AUTO-CREATED Kafka ticket for live blocker: {} → {}", item.getTicketId(), item.getJiraTitle());
            }
        }

        // Push updated board to all connected clients in real-time
        messagingTemplate.convertAndSend("/topic/live-items/" + sprintId, stored);
        log.info("Detected {} live items for sprint {} — board now has {} items",
                detected.size(), sprintId, stored.size());

        return detected;
    }

    public List<LiveActionItem> getLiveItems(String sprintId) {
        return Collections.unmodifiableList(liveItemStore.getOrDefault(sprintId, List.of()));
    }

    // ── Phase 3: AFTER meeting ──────────────────────────────────────────────

    /**
     * Ends the meeting: generates digest, extracts action tickets, publishes each ticket to Kafka.
     */
    public DigestResponse endMeeting(EndMeetingRequest req) {
        SprintContext ctx = getContextOrThrow(req.getSprintId());
        List<StandupUpdate> updates = getUpdatesOrThrow(req.getSprintId());

        DigestResponse digest = claudeService.generateDigest(
                ctx, updates, req.getMeetingNotes(), req.getDurationMinutes());

        digestStore.put(req.getSprintId(), digest);

        // Publish each ticket to Kafka
        if (digest.getTickets() != null) {
            digest.getTickets().forEach(ticket ->
                    kafkaProducerService.publishActionTicket(ticket));
            log.info("Published {} action tickets to Kafka for sprint {}",
                    digest.getTickets().size(), req.getSprintId());
        }

        // Broadcast digest to all connected team members
        messagingTemplate.convertAndSend("/topic/digest/" + req.getSprintId(), digest);

        return digest;
    }

    public Optional<DigestResponse> getDigest(String sprintId) {
        return Optional.ofNullable(digestStore.get(sprintId));
    }

    // ── Query helpers ───────────────────────────────────────────────────────

    public List<StandupUpdate> getUpdates(String sprintId) {
        return Collections.unmodifiableList(
                updateStore.getOrDefault(sprintId, List.of()));
    }

    public Optional<SprintContext> getContext(String sprintId) {
        return Optional.ofNullable(contextStore.get(sprintId));
    }

    public int getUpdateCount(String sprintId) {
        return updateStore.getOrDefault(sprintId, List.of()).size();
    }

    // ── Internal helpers ────────────────────────────────────────────────────

    private SprintContext getContextOrThrow(String sprintId) {
        return Optional.ofNullable(contextStore.get(sprintId))
                .orElseThrow(() -> new IllegalArgumentException(
                        "Sprint not found: " + sprintId + ". Register the sprint first."));
    }

    private List<StandupUpdate> getUpdatesOrThrow(String sprintId) {
        List<StandupUpdate> updates = updateStore.getOrDefault(sprintId, List.of());
        if (updates.isEmpty()) {
            throw new IllegalStateException(
                    "No standup updates submitted for sprint: " + sprintId);
        }
        return updates;
    }

    private List<String> computePendingMembers(String sprintId, List<StandupUpdate> updates) {
        // We don't know the expected names unless registered; return empty if context has no roster
        Set<String> submitted = updates.stream()
                .map(u -> u.getMemberName().toLowerCase())
                .collect(Collectors.toSet());
        // If a name roster was registered, compare against it (future extension point)
        return List.of(); // Placeholder: roster feature not required by current spec
    }

    private void broadcastUpdateCount(String sprintId) {
        SprintContext ctx = contextStore.get(sprintId);
        int count = updateStore.getOrDefault(sprintId, List.of()).size();
        int total = ctx != null ? ctx.getTeamSize() : defaultTeamSize;

        Map<String, Object> payload = Map.of(
                "sprintId", sprintId,
                "received", count,
                "expected", total,
                "allReceived", count >= total
        );
        messagingTemplate.convertAndSend("/topic/updates/" + sprintId, payload);
    }
}
