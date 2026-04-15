package com.jpmc.standupbot.config;

import com.jpmc.standupbot.model.StandupUpdate;
import com.jpmc.standupbot.model.ActionTicket;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.*;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;

import java.util.HashMap;
import java.util.Map;

@Configuration
public class KafkaConfig {

    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrapServers;

    // ── Topics ─────────────────────────────────────────────────────────────

    @Bean
    public NewTopic standupUpdatesTopic() {
        return TopicBuilder.name("standup.updates")
                .partitions(3)
                .replicas(1)
                .build();
    }

    @Bean
    public NewTopic standupTicketsTopic() {
        return TopicBuilder.name("standup.tickets")
                .partitions(3)
                .replicas(1)
                .build();
    }

    @Bean
    public NewTopic standupBriefingTopic() {
        return TopicBuilder.name("standup.briefing")
                .partitions(1)
                .replicas(1)
                .build();
    }

    // ── StandupUpdate Producer ──────────────────────────────────────────────

    @Bean
    public ProducerFactory<String, StandupUpdate> standupUpdateProducerFactory() {
        Map<String, Object> config = new HashMap<>();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class);
        return new DefaultKafkaProducerFactory<>(config);
    }

    @Bean
    public KafkaTemplate<String, StandupUpdate> standupUpdateKafkaTemplate() {
        return new KafkaTemplate<>(standupUpdateProducerFactory());
    }

    // ── ActionTicket Producer ───────────────────────────────────────────────

    @Bean
    public ProducerFactory<String, ActionTicket> actionTicketProducerFactory() {
        Map<String, Object> config = new HashMap<>();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class);
        return new DefaultKafkaProducerFactory<>(config);
    }

    @Bean
    public KafkaTemplate<String, ActionTicket> actionTicketKafkaTemplate() {
        return new KafkaTemplate<>(actionTicketProducerFactory());
    }

    // ── StandupUpdate Consumer ──────────────────────────────────────────────

    @Bean
    public ConsumerFactory<String, StandupUpdate> standupUpdateConsumerFactory() {
        JsonDeserializer<StandupUpdate> deserializer = new JsonDeserializer<>(StandupUpdate.class, false);
        deserializer.addTrustedPackages("com.jpmc.standupbot.model");

        Map<String, Object> config = new HashMap<>();
        config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        config.put(ConsumerConfig.GROUP_ID_CONFIG, "standupbot-group");
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        config.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);

        return new DefaultKafkaConsumerFactory<>(config, new StringDeserializer(), deserializer);
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, StandupUpdate> standupUpdateKafkaListenerContainerFactory() {
        ConcurrentKafkaListenerContainerFactory<String, StandupUpdate> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(standupUpdateConsumerFactory());
        return factory;
    }
}
