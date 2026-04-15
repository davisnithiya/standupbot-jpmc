package com.jpmc.standupbot.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** Returned AFTER the meeting: digest for the team + action tickets. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DigestResponse {
    private String sprintId;
    private String generatedAt;
    /** Full markdown digest (≤300 words) — safe to share with the whole team. */
    private String digestMarkdown;
    /** Structured action tickets extracted by Claude. */
    private List<ActionTicket> tickets;
    /** Raw duration in minutes as reported by the scrum master. */
    private int meetingDurationMinutes;
}
