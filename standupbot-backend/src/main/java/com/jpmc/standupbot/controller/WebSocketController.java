package com.jpmc.standupbot.controller;

import com.jpmc.standupbot.model.MeetingQuestion;
import com.jpmc.standupbot.service.StandupService;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.SendTo;
import org.springframework.stereotype.Controller;

import java.util.Map;

/**
 * WebSocket message handler for real-time standup Q&A during the meeting.
 * Clients subscribe to /topic/answer/{sprintId} for bot responses.
 */
@Controller
@RequiredArgsConstructor
public class WebSocketController {

    private final StandupService standupService;

    /**
     * Receives a question sent to /app/standup/question.
     * Broadcasts the answer to /topic/question-answer.
     */
    @MessageMapping("/standup/question")
    @SendTo("/topic/question-answer")
    public Map<String, String> handleQuestion(MeetingQuestion question) {
        String answer = standupService.answerQuestion(question);
        return Map.of(
                "sprintId", question.getSprintId(),
                "question", question.getQuestion(),
                "answer", answer,
                "askedBy", question.getAskedBy() != null ? question.getAskedBy() : "anonymous"
        );
    }
}
