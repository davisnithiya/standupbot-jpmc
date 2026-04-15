package com.jpmc.standupbot.model;

import lombok.Data;

@Data
public class SpeechAnalysisRequest {
    private String sprintId;
    /** Raw transcribed text from the meeting room */
    private String transcript;
    /** Optional speaker hint from client */
    private String speaker;
}
