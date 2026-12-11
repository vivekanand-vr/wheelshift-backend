package com.wheelshiftpro.config;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Refuses to start the {@code prod} profile with a development Kafka setup (issue 038): the topics must be
 * replicated (replication factor ≥ 3, {@code min.insync.replicas} ≥ 2, so {@code acks=all} survives a broker
 * loss) and the connection must be encrypted ({@code SSL} or {@code SASL_SSL}); plaintext is refused.
 */
@Component
@Profile("prod")
public class KafkaProductionGuard {

    static final Set<String> SECURE_PROTOCOLS = Set.of("SSL", "SASL_SSL");

    private final int replicas;
    private final int minInsyncReplicas;
    private final String securityProtocol;

    public KafkaProductionGuard(@Value("${wheelshift.kafka.topic.replicas:1}") int replicas,
                                @Value("${wheelshift.kafka.topic.min-insync-replicas:0}") int minInsyncReplicas,
                                @Value("${spring.kafka.security.protocol:PLAINTEXT}") String securityProtocol) {
        this.replicas = replicas;
        this.minInsyncReplicas = minInsyncReplicas;
        this.securityProtocol = securityProtocol;
    }

    @PostConstruct
    void verify() {
        check(replicas, minInsyncReplicas, securityProtocol);
    }

    static void check(int replicas, int minInsyncReplicas, String securityProtocol) {
        if (replicas < 3) {
            throw new IllegalStateException("prod requires wheelshift.kafka.topic.replicas >= 3 (KAFKA_TOPIC_REPLICAS) but was "
                    + replicas);
        }
        if (minInsyncReplicas < 2) {
            throw new IllegalStateException("prod requires wheelshift.kafka.topic.min-insync-replicas >= 2 "
                    + "(KAFKA_MIN_INSYNC_REPLICAS) but was " + minInsyncReplicas);
        }
        if (securityProtocol == null || !SECURE_PROTOCOLS.contains(securityProtocol.trim().toUpperCase())) {
            throw new IllegalStateException("prod requires spring.kafka.security.protocol SSL or SASL_SSL "
                    + "(KAFKA_SECURITY_PROTOCOL) but was " + securityProtocol);
        }
    }
}
