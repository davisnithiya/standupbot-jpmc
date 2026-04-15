package com.jpmc.standupbot.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** Returned to the scrum master BEFORE the meeting: structured AI briefing. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BriefingResponse {
    private String sprintId;
    private String generatedAt;
    /** Full markdown briefing text from Claude. */
    private String briefingMarkdown;
    /** Number of blockers detected (quick scan). */
    private int blockerCount;
    /** Whether all expected team members have submitted updates. */
    private boolean allUpdatesReceived;
    /** Names of members who have NOT submitted their update yet. */
    private List<String> pendingMembers;
}
