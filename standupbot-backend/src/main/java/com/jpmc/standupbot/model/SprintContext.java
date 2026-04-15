package com.jpmc.standupbot.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

/**
 * Context for the current sprint, injected into every Claude prompt.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SprintContext {

    private String sprintId;

    @Builder.Default
    private int dayNumber = 1;

    @Builder.Default
    private int teamSize = 5;

    @Builder.Default
    private LocalDate date = LocalDate.now();

    /** Total sprint duration in working days (default: 10 days for a 2-week sprint). */
    @Builder.Default
    private int sprintDurationDays = 10;
}
