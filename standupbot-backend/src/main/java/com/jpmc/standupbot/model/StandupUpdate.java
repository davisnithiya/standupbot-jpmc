package com.jpmc.standupbot.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * A single team member's standup update for one sprint day.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StandupUpdate {

    @Builder.Default
    private String id = UUID.randomUUID().toString();

    @NotBlank(message = "sprintId is required")
    private String sprintId;

    @NotBlank(message = "memberName is required")
    private String memberName;

    @NotBlank(message = "role is required")
    private String role;

    @NotBlank(message = "completedYesterday is required")
    private String completedYesterday;

    @NotBlank(message = "doingToday is required")
    private String doingToday;

    /** Use "None" when no blockers — never leave blank. */
    @NotBlank(message = "blockers field is required (use 'None' if no blockers)")
    private String blockers;

    @Builder.Default
    private Instant submittedAt = Instant.now();

    @JsonProperty("hasBlocker")
    public boolean hasBlocker() {
        return blockers != null
                && !blockers.isBlank()
                && !blockers.equalsIgnoreCase("none")
                && !blockers.equalsIgnoreCase("n/a")
                && !blockers.equalsIgnoreCase("no blockers");
    }
}
