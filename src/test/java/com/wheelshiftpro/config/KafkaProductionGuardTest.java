package com.wheelshiftpro.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KafkaProductionGuardTest {

    @Test
    @DisplayName("prod needs 3 replicas, min ISR 2 and an encrypted protocol")
    void rules() {
        assertThatCode(() -> KafkaProductionGuard.check(3, 2, "SASL_SSL")).doesNotThrowAnyException();
        assertThatCode(() -> KafkaProductionGuard.check(3, 2, "ssl")).doesNotThrowAnyException();
        assertThatThrownBy(() -> KafkaProductionGuard.check(1, 2, "SASL_SSL")).hasMessageContaining("replicas");
        assertThatThrownBy(() -> KafkaProductionGuard.check(3, 1, "SASL_SSL")).hasMessageContaining("min-insync");
        assertThatThrownBy(() -> KafkaProductionGuard.check(3, 2, "PLAINTEXT")).hasMessageContaining("SSL");
        assertThatThrownBy(() -> KafkaProductionGuard.check(3, 2, "SASL_PLAINTEXT")).hasMessageContaining("SSL");
    }
}
