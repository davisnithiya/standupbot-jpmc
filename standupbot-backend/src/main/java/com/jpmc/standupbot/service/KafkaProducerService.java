package com.jpmc.standupbot.service;

import com.jpmc.standupbot.model.ActionTicket;
import com.jpmc.standupbot.model.StandupUpdate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Service;

import java.util.concurrent.CompletableFuture;

/**
 * Publishes events to Kafka topics used by the standup workflow.
 *
 * <p>Topics:
 * <ul>
 *   <li>{@code standup.updates}  — one message per member update.</li>
 *   <li>{@code standup.tickets}  — one message per action ticket extracted after the meeting.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KafkaProducerService {

    private final KafkaTemplate<String, StandupUpdate> standupUpdateKafkaTemplate;
    private final KafkaTemplate<String, ActionTicket>  actionTicketKafkaTemplate;

    /** Publishes a standup update. Key = sprintId for partition routing. */
    public void publishStandupUpdate(StandupUpdate update) {
        CompletableFuture<SendResult<String, StandupUpdate>> future =
                standupUpdateKafkaTemplate.send("standup.updates", update.getSprintId(), update);

        future.whenComplete((result, ex) -> {
            if (ex != null) {
                log.error("Failed to publish standup update for {} in sprint {}: {}",
                        update.getMemberName(), update.getSprintId(), ex.getMessage());
            } else {
                log.debug("Published standup update for {} → partition {}, offset {}",
                        update.getMemberName(),
                        result.getRecordMetadata().partition(),
                        result.getRecordMetadata().offset());
            }
        });
    }

    /** Publishes an action ticket extracted from the post-meeting digest. */
    public void publishActionTicket(ActionTicket ticket) {
        CompletableFuture<SendResult<String, ActionTicket>> future =
                actionTicketKafkaTemplate.send("standup.tickets", ticket.getSprintId(), ticket);

        future.whenComplete((result, ex) -> {
            if (ex != null) {
                log.error("Failed to publish action ticket '{}': {}", ticket.getTitle(), ex.getMessage());
            } else {
                log.info("Published action ticket '{}' [{}] → partition {}, offset {}",
                        ticket.getTitle(),
                        ticket.getPriority(),
                        result.getRecordMetadata().partition(),
                        result.getRecordMetadata().offset());
            }
        });
    }
}
