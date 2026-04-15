package com.jpmc.standupbot.model;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A question asked by a team member DURING the standup meeting. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MeetingQuestion {

    @NotBlank(message = "sprintId is required")
    private String sprintId;

    @NotBlank(message = "question is required")
    private String question;

    /** Optional: the person asking (for context). */
    private String askedBy;
}
