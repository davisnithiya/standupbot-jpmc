package com.jpmc.standupbot.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jpmc.standupbot.model.ActionTicket;
import com.jpmc.standupbot.model.DigestResponse;
import com.jpmc.standupbot.model.LiveActionItem;
import com.jpmc.standupbot.model.SprintContext;
import com.jpmc.standupbot.model.StandupUpdate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Integrates with the Groq API (OpenAI-compatible) to power all three standup phases.
 *
 * <p>Three operations:
 * <ol>
 *   <li>{@link #generateBriefing} — BEFORE meeting: analyse updates, detect blockers.</li>
 *   <li>{@link #answerQuestion}   — DURING meeting: answer ad-hoc team queries.</li>
 *   <li>{@link #generateDigest}   — AFTER meeting: produce digest + action tickets.</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ClaudeService {

    private static final String GROQ_API_URL = "https://api.groq.com/openai/v1/chat/completions";
    private static final String DIGEST_DELIMITER = "---TICKETS---";

    @Value("${groq.api.key}")
    private String apiKey;

    @Value("${groq.api.model:llama-3.3-70b-versatile}")
    private String model;

    @Value("${groq.api.max-tokens:1500}")
    private int maxTokens;

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    // ── System prompt (StandupBot persona) ─────────────────────────────────

    private static final String SYSTEM_PROMPT = """
            You are StandupBot, an AI assistant embedded in an agile team's daily standup workflow at JPMorgan Chase (JPMC).

            Your team is a small feature development squad of 5 engineers running 2-week sprints. The standup meeting is 15 minutes and must stay focused and efficient.

            YOUR RULES:
            - Always be concise. Engineers are busy. Every word must earn its place.
            - Never invent information. Only use what members have submitted.
            - Flag blockers immediately — they are the highest priority item in any standup.
            - When extracting action items, be specific: who owns it, what exactly needs to happen.
            - Use agile terminology correctly: blocker, action item, acceptance criteria, velocity, sprint, story point, definition of done.
            - Maintain a professional but direct tone — this is a banking engineering team.
            - Never expose one member's personal frustrations or private notes to the whole team.
            - If information is missing or ambiguous, say so clearly rather than guessing.
            """;

    // ── Phase 1: BEFORE meeting — Scrum Master Briefing ────────────────────

    /**
     * Builds the briefing prompt and calls Claude.
     * Triggered by the Kafka consumer once all team updates have landed.
     *
     * @return Raw markdown briefing string (sections: TEAM STATUS SUMMARY, BLOCKERS DETECTED, etc.)
     */
    public String generateBriefing(SprintContext ctx, List<StandupUpdate> updates) {
        String prompt = buildBriefingPrompt(ctx, updates);
        log.info("Generating briefing for sprint {} with {} updates", ctx.getSprintId(), updates.size());
        return callClaude(prompt);
    }

    // ── Phase 2: DURING meeting — Ad-hoc Q&A ───────────────────────────────

    /**
     * Answers a quick question during the standup using the submitted updates as context.
     */
    public String answerQuestion(SprintContext ctx, List<StandupUpdate> updates, String question, String askedBy) {
        String prompt = buildQuestionPrompt(ctx, updates, question, askedBy);
        log.info("Answering meeting question for sprint {}: {}", ctx.getSprintId(), question);
        return callClaude(prompt);
    }

    // ── Phase 3: AFTER meeting — Digest + Tickets ──────────────────────────

    /**
     * Generates the team digest and extracts action tickets.
     * Splits the response on {@value #DIGEST_DELIMITER}.
     */
    public DigestResponse generateDigest(SprintContext ctx,
                                         List<StandupUpdate> updates,
                                         String meetingNotes,
                                         int durationMinutes) {
        String prompt = buildDigestPrompt(ctx, updates, meetingNotes, durationMinutes);
        log.info("Generating digest for sprint {} ({}min meeting)", ctx.getSprintId(), durationMinutes);

        String rawResponse = callClaude(prompt);
        return parseDigestResponse(ctx.getSprintId(), rawResponse, durationMinutes);
    }

    // ── Prompt builders ─────────────────────────────────────────────────────

    String buildBriefingPrompt(SprintContext ctx, List<StandupUpdate> updates) {
        StringBuilder sb = new StringBuilder();
        sb.append("Sprint: ").append(ctx.getSprintId())
          .append(" | Day ").append(ctx.getDayNumber())
          .append(" of ").append(ctx.getSprintDurationDays())
          .append(" | Team size: ").append(ctx.getTeamSize())
          .append(" members | Date: ").append(ctx.getDate()).append("\n\n");

        sb.append("The following standup updates have been submitted by all team members:\n\n");

        for (StandupUpdate u : updates) {
            sb.append("--- ").append(u.getMemberName())
              .append(" (").append(u.getRole()).append(") ---\n");
            sb.append("Completed yesterday : ").append(u.getCompletedYesterday()).append("\n");
            sb.append("Doing today         : ").append(u.getDoingToday()).append("\n");
            sb.append("Blockers            : ").append(u.getBlockers()).append("\n\n");
        }

        sb.append("""
                Analyse these updates as a group — not one by one — and produce a structured briefing using EXACTLY these sections:

                ## TEAM STATUS SUMMARY
                One paragraph. Overall health of the sprint day. Are we on track?

                ## BLOCKERS DETECTED
                Each blocker as a bullet. Format: [WHO] is blocked by [WHAT]. Note if it affects others.
                If none: "None identified."

                ## CROSS-DEPENDENCIES
                Any case where Person A's work must complete before Person B can proceed today.
                Be specific. If none: "None identified."

                ## SUGGESTED MEETING AGENDA
                Numbered list. Most urgent first. One line per item. Max 6 items.
                The scrum master will follow this during the meeting.

                ## QUICK WINS
                Items that can be resolved in under 2 minutes outside the main discussion.

                Keep the total briefing under 250 words. The scrum master reads this in 60 seconds before joining the call.
                """);

        return sb.toString();
    }

    String buildQuestionPrompt(SprintContext ctx, List<StandupUpdate> updates, String question, String askedBy) {
        StringBuilder sb = new StringBuilder();
        sb.append("Sprint: ").append(ctx.getSprintId())
          .append(" | Date: ").append(ctx.getDate()).append("\n\n");
        sb.append("CURRENT TEAM UPDATES:\n");

        for (StandupUpdate u : updates) {
            sb.append("- ").append(u.getMemberName())
              .append(" (").append(u.getRole()).append("): Done=")
              .append(u.getCompletedYesterday())
              .append(", Today=").append(u.getDoingToday())
              .append(", Blockers=").append(u.getBlockers()).append("\n");
        }

        sb.append("\nQUESTION");
        if (askedBy != null && !askedBy.isBlank()) {
            sb.append(" from ").append(askedBy);
        }
        sb.append(": ").append(question).append("\n\n");
        sb.append("Answer concisely — max 3 sentences. Use only information from the updates above.");

        return sb.toString();
    }

    String buildDigestPrompt(SprintContext ctx,
                              List<StandupUpdate> updates,
                              String meetingNotes,
                              int durationMinutes) {
        StringBuilder sb = new StringBuilder();
        sb.append("Sprint: ").append(ctx.getSprintId())
          .append(" | Date: ").append(ctx.getDate()).append("\n");
        sb.append("The standup meeting has just ended. Duration: ")
          .append(durationMinutes).append(" minutes.\n\n");

        sb.append("MEMBER UPDATES SUBMITTED BEFORE THE MEETING:\n");
        for (StandupUpdate u : updates) {
            sb.append(u.getMemberName()).append(" (").append(u.getRole()).append("):\n");
            sb.append("  Done      : ").append(u.getCompletedYesterday()).append("\n");
            sb.append("  Today     : ").append(u.getDoingToday()).append("\n");
            sb.append("  Blockers  : ").append(u.getBlockers()).append("\n\n");
        }

        sb.append("NOTES CAPTURED DURING THE MEETING:\n").append(meetingNotes).append("\n\n");

        sb.append("YOUR TASK — produce TWO outputs separated by the exact delimiter: ---TICKETS---\n\n");

        sb.append("OUTPUT 1: Team digest (before the delimiter)\n");
        sb.append("Write a concise digest to be sent to the whole team after the standup.\n");
        sb.append("Format:\n\n");
        sb.append("## STANDUP DIGEST — ").append(ctx.getSprintId())
          .append(" | ").append(ctx.getDate()).append("\n\n");
        sb.append("""
                ### What we accomplished yesterday
                Short bullets per member.

                ### Today's focus
                What the team is collectively driving toward.

                ### Active blockers & owners
                Unresolved blockers and who is resolving each one.

                ### Action items
                Numbered. Each with: what, who, by when (if mentioned).

                ### Sprint health
                One sentence. On track / at risk / blocked.

                Keep the digest under 300 words. Tone: clear, factual, team-facing.

                ---TICKETS---

                OUTPUT 2: Action items as JSON (after the delimiter)
                Return ONLY a valid JSON array. No explanation. No markdown fences.
                Extract every blocker and action item that needs tracking as a ticket.

                [
                  {
                    "title": "max 10 words",
                    "description": "what needs to happen and why",
                    "assignee": "exact member name from the updates",
                    "priority": "HIGH | MEDIUM | LOW",
                    "sourceType": "BLOCKER | ACTION_ITEM | FOLLOW_UP"
                  }
                ]

                Rules:
                - BLOCKER tickets are always HIGH priority
                - Only create tickets for real trackable work items
                - If the same issue affects multiple people, create one ticket and assign to the blocker owner
                - Maximum 6 tickets
                - If no action items exist, return: []
                """);

        return sb.toString();
    }

    // ── Groq API call (OpenAI-compatible) ──────────────────────────────────

    private String callClaude(String userMessage) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Authorization", "Bearer " + apiKey);

        Map<String, Object> body = Map.of(
                "model", model,
                "max_tokens", maxTokens,
                "messages", List.of(
                        Map.of("role", "system", "content", SYSTEM_PROMPT),
                        Map.of("role", "user",   "content", userMessage)
                )
        );

        HttpEntity<Map<String, Object>> request = new HttpEntity<>(body, headers);

        try {
            ResponseEntity<Map> response = restTemplate.exchange(
                    GROQ_API_URL, HttpMethod.POST, request, Map.class);

            if (response.getStatusCode() == HttpStatus.OK && response.getBody() != null) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> choices =
                        (List<Map<String, Object>>) response.getBody().get("choices");
                if (choices != null && !choices.isEmpty()) {
                    Map<String, Object> message = (Map<String, Object>) choices.get(0).get("message");
                    return (String) message.get("content");
                }
            }
            throw new RuntimeException("Empty or unexpected response from Groq API");
        } catch (Exception e) {
            log.error("Groq API call failed: {}", e.getMessage(), e);
            throw new RuntimeException("Groq API unavailable: " + e.getMessage(), e);
        }
    }

    // ── Response parser ─────────────────────────────────────────────────────

    private DigestResponse parseDigestResponse(String sprintId, String raw, int durationMinutes) {
        String digestMarkdown;
        List<ActionTicket> tickets;

        int delimiterIndex = raw.indexOf(DIGEST_DELIMITER);
        if (delimiterIndex == -1) {
            log.warn("Delimiter '{}' not found in Claude response — treating entire response as digest", DIGEST_DELIMITER);
            digestMarkdown = raw.trim();
            tickets = List.of();
        } else {
            digestMarkdown = raw.substring(0, delimiterIndex).trim();
            String jsonPart = raw.substring(delimiterIndex + DIGEST_DELIMITER.length()).trim();

            tickets = parseTicketsJson(sprintId, jsonPart);
        }

        return DigestResponse.builder()
                .sprintId(sprintId)
                .generatedAt(Instant.now().toString())
                .digestMarkdown(digestMarkdown)
                .tickets(tickets)
                .meetingDurationMinutes(durationMinutes)
                .build();
    }

    private List<ActionTicket> parseTicketsJson(String sprintId, String json) {
        try {
            // Strip any accidental markdown code fences
            String cleaned = json.replaceAll("```json", "").replaceAll("```", "").trim();
            List<ActionTicket> tickets = objectMapper.readValue(
                    cleaned, new TypeReference<List<ActionTicket>>() {});
            // Stamp each ticket with the sprint ID
            tickets.forEach(t -> t.setSprintId(sprintId));
            return tickets;
        } catch (Exception e) {
            log.error("Failed to parse action tickets JSON: {}", e.getMessage());
            log.debug("Raw JSON that failed: {}", json);
            return List.of();
        }
    }

    // ── Speech Analysis (DURING meeting) ───────────────────────────────────

    /**
     * Analyses a short transcript fragment captured during the live meeting.
     * Returns a list of detected blockers / action items as {@link LiveActionItem}s.
     */
    public List<LiveActionItem> analyzeSpeech(SprintContext ctx,
                                              List<StandupUpdate> updates,
                                              String transcript,
                                              String speaker) {
        String prompt = buildSpeechAnalysisPrompt(ctx, updates, transcript, speaker);
        log.info("Analysing speech fragment for sprint {}: \"{}\"", ctx.getSprintId(),
                transcript.length() > 80 ? transcript.substring(0, 80) + "…" : transcript);

        String raw = callClaude(prompt);
        return parseLiveItems(ctx.getSprintId(), raw);
    }

    String buildSpeechAnalysisPrompt(SprintContext ctx, List<StandupUpdate> updates,
                                     String transcript, String speaker) {
        StringBuilder sb = new StringBuilder();
        sb.append("Sprint: ").append(ctx.getSprintId())
          .append(" | Date: ").append(ctx.getDate()).append("\n\n");

        sb.append("KNOWN TEAM MEMBERS:\n");
        for (StandupUpdate u : updates) {
            sb.append("- ").append(u.getMemberName())
              .append(" (").append(u.getRole()).append(")");
            if (u.hasBlocker()) {
                sb.append(" [HAS PRE-SUBMITTED BLOCKER: ").append(u.getBlockers()).append("]");
            }
            sb.append("\n");
        }

        sb.append("\nSPEAKER (if known): ").append(speaker != null && !speaker.isBlank() ? speaker : "Unknown").append("\n");
        sb.append("TRANSCRIPT FRAGMENT:\n\"").append(transcript).append("\"\n\n");

        sb.append("""
                Analyse this transcript for action items and blockers spoken during the standup.
                Return ONLY a valid JSON array. No explanation. No markdown fences.

                For each item found:
                [
                  {
                    "jiraTitle": "max 8 words suitable as a JIRA ticket title",
                    "description": "1–2 sentences explaining what was said and what needs to happen",
                    "assignee": "exact name from the team roster, or 'Unknown' if unclear",
                    "type": "BLOCKER | ACTION_ITEM | DEPENDENCY | RISK",
                    "priority": "CRITICAL | HIGH | MEDIUM | LOW",
                    "sourceFragment": "exact words from the transcript that triggered this"
                  }
                ]

                Rules:
                - BLOCKERS are always CRITICAL or HIGH priority
                - Only create an item if the transcript clearly implies work is blocked, an action was agreed, or a risk was raised
                - Do NOT create items for routine status updates ("I will continue working on X")
                - If nothing actionable is detected, return: []
                - Maximum 3 items per fragment
                """);

        return sb.toString();
    }

    private List<LiveActionItem> parseLiveItems(String sprintId, String raw) {
        try {
            String cleaned = raw.replaceAll("```json", "").replaceAll("```", "").trim();
            // Find first '[' to handle any preamble the model might add
            int start = cleaned.indexOf('[');
            int end = cleaned.lastIndexOf(']');
            if (start == -1 || end == -1) return List.of();
            cleaned = cleaned.substring(start, end + 1);

            List<LiveActionItem> items = objectMapper.readValue(
                    cleaned, new TypeReference<List<LiveActionItem>>() {});
            items.forEach(item -> item.setSprintId(sprintId));
            return items;
        } catch (Exception e) {
            log.error("Failed to parse live action items JSON: {}", e.getMessage());
            return List.of();
        }
    }
}
