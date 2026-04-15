package com.jpmc.standupbot.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * A trackable work item extracted from the standup digest by ClaudeService.
 * Published to the standup.tickets Kafka topic after each standup meeting.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ActionTicket {

    @Builder.Default
    private String id = UUID.randomUUID().toString();

    private String sprintId;

    /** Max 10 words — suitable as a JIRA/issue title. */
    private String title;

    /** What needs to happen and why. */
    private String description;

    /** Exact member name from the standup updates. */
    private String assignee;

    private Priority priority;

    private SourceType sourceType;

    public enum Priority {
        HIGH, MEDIUM, LOW
    }

    public enum SourceType {
        BLOCKER, ACTION_ITEM, FOLLOW_UP
    }
}
