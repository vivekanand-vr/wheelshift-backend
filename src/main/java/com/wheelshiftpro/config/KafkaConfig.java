package com.wheelshiftpro.config;

import com.wheelshiftpro.messaging.NotificationJobMessage;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.*;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;

import java.util.HashMap;
import java.util.Map;

/**
 * Kafka configuration for async notification delivery.
 * Uses the official apache/kafka image (KRaft mode, no Zookeeper).
 *
 * Topics:
 *   notification.jobs.inapp  — IN_APP jobs
 *   notification.jobs.email  — EMAIL jobs
 *   notification.jobs.push   — PUSH jobs (mobile app)
 *   <topic>.DLT              — records that still failed after the retries (inspect / replay by hand)
 */
@Configuration
@EnableKafka
public class KafkaConfig {

    // ── Topic name constants ─────────────────────────────────────────────────
    public static final String TOPIC_INAPP  = "notification.jobs.inapp";
    public static final String TOPIC_EMAIL  = "notification.jobs.email";
    public static final String TOPIC_PUSH   = "notification.jobs.push";
    public static final String GROUP_INAPP  = "notification-inapp-consumer-group";
    public static final String GROUP_EMAIL  = "notification-email-consumer-group";
    public static final String GROUP_PUSH   = "notification-push-consumer-group";
    public static final String DLT_SUFFIX   = ".DLT";
    public static final String TOPIC_INAPP_DLT = TOPIC_INAPP + DLT_SUFFIX;
    public static final String TOPIC_EMAIL_DLT = TOPIC_EMAIL + DLT_SUFFIX;
    public static final String TOPIC_PUSH_DLT = TOPIC_PUSH + DLT_SUFFIX;

    @Value("${spring.kafka.bootstrap-servers:localhost:9092}")
    private String bootstrapServers;

    /** Delivery attempts after the first failure before a record is dead-lettered. */
    @Value("${notification.kafka.retry.attempts:4}")
    private long retryAttempts;

    /** Pause between those attempts. */
    @Value("${notification.kafka.retry.interval-ms:2000}")
    private long retryIntervalMs;

    /** Partitions per notification topic. */
    @Value("${wheelshift.kafka.topic.partitions:3}")
    private int topicPartitions;

    /** Replication factor of the topics this app creates: 1 for the dev broker, 3 in prod (issue 038). */
    @Value("${wheelshift.kafka.topic.replicas:1}")
    private int topicReplicas;

    /** {@code min.insync.replicas} for the topics; 0 = broker default (dev). Prod: 2. */
    @Value("${wheelshift.kafka.topic.min-insync-replicas:0}")
    private int topicMinInsyncReplicas;

    /** Start the listener containers with the context (integration tests switch this off). */
    @Value("${wheelshift.kafka.listeners.auto-startup:true}")
    private boolean listenersAutoStartup;

    private final org.springframework.core.env.Environment environment;

    public KafkaConfig(org.springframework.core.env.Environment environment) {
        this.environment = environment;
    }

    // ── Topics ───────────────────────────────────────────────────────────────

    private NewTopic topic(String name) {
        TopicBuilder builder = TopicBuilder.name(name).partitions(topicPartitions).replicas(topicReplicas);
        if (topicMinInsyncReplicas > 0) {
            builder.config("min.insync.replicas", String.valueOf(topicMinInsyncReplicas));
        }
        return builder.build();
    }

    /**
     * Client settings shared by the producer and consumer: {@code spring.kafka.security.protocol} and every raw
     * {@code spring.kafka.properties.*} entry (SASL mechanism and JAAS config, SSL trust store, …). The factories
     * here are built by hand, so without this the {@code spring.kafka.*} security settings would not apply.
     */
    Map<String, Object> commonClientProperties() {
        Map<String, Object> config = new HashMap<>();
        config.put("bootstrap.servers", bootstrapServers);
        org.springframework.boot.context.properties.bind.Binder.get(environment)
                .bind("spring.kafka.properties",
                        org.springframework.boot.context.properties.bind.Bindable.mapOf(String.class, String.class))
                .ifBound(config::putAll);
        String protocol = environment.getProperty("spring.kafka.security.protocol");
        if (protocol != null && !protocol.isBlank()) {
            config.put("security.protocol", protocol);
        }
        return config;
    }

    /**
     * Creates the {@link NewTopic} beans below on the broker at startup. Spring Boot 4 only auto-configures this in
     * {@code spring-boot-starter-kafka}; the project depends on plain {@code spring-kafka}, so without this bean no
     * topic is ever created, and with {@code auto.create.topics.enable=false} on the broker the consumers poll
     * {@code UNKNOWN_TOPIC_OR_PARTITION} forever. Set {@code spring.kafka.admin.auto-create=false} to skip creation
     * (the integration tests have no broker).
     */
    @Bean
    public KafkaAdmin kafkaAdmin(@Value("${spring.kafka.admin.auto-create:true}") boolean autoCreate,
                                 @Value("${spring.kafka.admin.fail-fast:true}") boolean failFast) {
        KafkaAdmin admin = new KafkaAdmin(commonClientProperties());
        admin.setAutoCreate(autoCreate);
        // Fail startup if the broker is down instead of silently never creating topics (dev turns this off)
        admin.setFatalIfBrokerNotAvailable(autoCreate && failFast);
        return admin;
    }

    @Bean
    public NewTopic inappTopic() {
        return topic(TOPIC_INAPP);
    }

    @Bean
    public NewTopic inappDeadLetterTopic() {
        return topic(TOPIC_INAPP_DLT);
    }

    @Bean
    public NewTopic emailDeadLetterTopic() {
        return topic(TOPIC_EMAIL_DLT);
    }

    @Bean
    public NewTopic emailTopic() {
        return topic(TOPIC_EMAIL);
    }

    @Bean
    public NewTopic pushTopic() {
        return topic(TOPIC_PUSH);
    }

    @Bean
    public NewTopic pushDeadLetterTopic() {
        return topic(TOPIC_PUSH_DLT);
    }

    // ── Producer ─────────────────────────────────────────────────────────────

    @Bean
    public ProducerFactory<String, NotificationJobMessage> notificationProducerFactory() {
        Map<String, Object> config = commonClientProperties();
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG,
                "org.springframework.kafka.support.serializer.JsonSerializer");
        // Idempotent producer — prevents duplicate deliveries on retries
        config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        config.put(ProducerConfig.ACKS_CONFIG, "all");
        config.put(ProducerConfig.RETRIES_CONFIG, 3);
        return new DefaultKafkaProducerFactory<>(config);
    }

    @Bean
    public KafkaTemplate<String, NotificationJobMessage> notificationKafkaTemplate() {
        return new KafkaTemplate<>(notificationProducerFactory());
    }

    // ── Consumer ─────────────────────────────────────────────────────────────

    @Bean
    public ConsumerFactory<String, NotificationJobMessage> notificationConsumerFactory() {
        Map<String, Object> config = commonClientProperties();
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        config.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        config.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        config.put(ErrorHandlingDeserializer.KEY_DESERIALIZER_CLASS, StringDeserializer.class);
        config.put(ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS,
                "org.springframework.kafka.support.serializer.JsonDeserializer");
        config.put("spring.json.value.default.type",
                "com.wheelshiftpro.messaging.NotificationJobMessage");
        config.put("spring.json.trusted.packages", "com.wheelshiftpro.*");
        config.put("spring.json.use.type.headers", false);
        return new DefaultKafkaConsumerFactory<>(config);
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, NotificationJobMessage>
    notificationKafkaListenerContainerFactory() {
        ConcurrentKafkaListenerContainerFactory<String, NotificationJobMessage> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(notificationConsumerFactory());
        // Manual acknowledgement — we ack only after successful Redis publish
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL_IMMEDIATE);
        // A listener failure is retried, then dead-lettered; the offset moves on only after that
        factory.setCommonErrorHandler(notificationErrorHandler());
        factory.setConcurrency(2);
        factory.setAutoStartup(listenersAutoStartup);
        return factory;
    }

    /**
     * Failed records are retried {@code notification.kafka.retry.attempts} times, {@code retry.interval-ms} apart
     * (the container seeks back, so later records of the partition wait), then published to
     * {@code <topic>.DLT} with the failure in the headers and committed. Nothing is skipped silently.
     */
    @Bean
    public DefaultErrorHandler notificationErrorHandler() {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(notificationKafkaTemplate(),
                (record, ex) -> new TopicPartition(record.topic() + DLT_SUFFIX, record.partition()));
        return new DefaultErrorHandler(recoverer, new FixedBackOff(retryIntervalMs, retryAttempts));
    }
}
