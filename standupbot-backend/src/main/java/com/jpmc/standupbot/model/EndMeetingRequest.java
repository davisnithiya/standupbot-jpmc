package com.jpmc.standupbot.model;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Payload sent by the scrum master to close the meeting. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EndMeetingRequest {

    @NotBlank(message = "sprintId is required")
    private String sprintId;

    /** Duration of the standup in minutes. */
    @Min(value = 1, message = "durationMinutes must be at least 1")
    private int durationMinutes;

    /** Notes captured by the scrum master during the meeting. */
    @NotBlank(message = "meetingNotes are required (use 'No notes' if none)")
    private String meetingNotes;
}
