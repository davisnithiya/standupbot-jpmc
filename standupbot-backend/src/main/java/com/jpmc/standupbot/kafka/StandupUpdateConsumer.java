package com.jpmc.standupbot.kafka;

import com.jpmc.standupbot.model.BriefingResponse;
import com.jpmc.standupbot.model.SprintContext;
import com.jpmc.standupbot.model.StandupUpdate;
import com.jpmc.standupbot.service.StandupService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Consumes messages from the {@code standup.updates} topic.
 *
 * <p>Once the update count for a sprint reaches the configured team size,
 * it triggers briefing generation in {@link StandupService}.
 *
 * <p>The count is tracked per sprint ID using a thread-safe counter.
 * This handles the case where multiple instances could consume the same topic
 * (Kafka consumer group ensures each message is processed once).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StandupUpdateConsumer {

    private final StandupService standupService;

    @Value("${standup.team-size:5}")
    private int defaultTeamSize;

    /** Per-sprint Kafka-received count (separate from the service store to be stateless-safe). */
    private final Map<String, AtomicInteger> kafkaReceiveCount = new ConcurrentHashMap<>();

    @KafkaListener(
            topics = "standup.updates",
            groupId = "standupbot-group",
            containerFactory = "standupUpdateKafkaListenerContainerFactory"
    )
    public void consume(StandupUpdate update) {
        String sprintId = update.getSprintId();
        log.info("Kafka consumed standup update: {} (sprint {})", update.getMemberName(), sprintId);

        AtomicInteger count = kafkaReceiveCount
                .computeIfAbsent(sprintId, k -> new AtomicInteger(0));

        int received = count.incrementAndGet();

        int expectedSize = standupService.getContext(sprintId)
                .map(SprintContext::getTeamSize)
                .orElse(defaultTeamSize);

        log.info("Sprint {} update progress: {}/{}", sprintId, received, expectedSize);

        if (received >= expectedSize) {
            log.info("All {} updates received for sprint {} — triggering briefing generation", expectedSize, sprintId);
            try {
                BriefingResponse briefing = standupService.generateBriefing(sprintId);
                log.info("Briefing generated for sprint {} — {} blockers detected",
                        sprintId, briefing.getBlockerCount());
                // Reset counter for potential re-runs (e.g., end of day re-submission)
                count.set(0);
            } catch (Exception e) {
                log.error("Briefing generation failed for sprint {}: {}", sprintId, e.getMessage(), e);
            }
        }
    }
}
