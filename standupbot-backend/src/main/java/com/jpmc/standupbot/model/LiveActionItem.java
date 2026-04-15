package com.jpmc.standupbot.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LiveActionItem {

    private String id;
    private String sprintId;

    /** SHORT title suitable for a JIRA ticket (≤10 words) */
    private String jiraTitle;

    /** Detailed description of what needs to happen */
    private String description;

    /** Person who owns this (detected from transcript / sprint roster) */
    private String assignee;

    private Type type;

    private Priority priority;

    /** Auto-generated JIRA-style ticket ID, e.g. STAND-007 */
    private String ticketId;

    @Builder.Default
    private String detectedAt = Instant.now().toString();

    /** The raw transcript fragment that triggered this item */
    private String sourceFragment;

    /** Whether this was already present in pre-meeting updates */
    private boolean fromPreMeeting;

    public enum Type {
        BLOCKER, ACTION_ITEM, DEPENDENCY, RISK
    }

    public enum Priority {
        CRITICAL, HIGH, MEDIUM, LOW
    }

    /** List wrapper used as the AI response payload */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AnalysisResult {
        private List<LiveActionItem> items;
        private boolean blockersFound;
    }
}
