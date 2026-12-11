package com.wheelshiftpro.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on the {@code @Scheduled} jobs (reservation expiry, notification digest and republishing, capacity and
 * inquiry alerts, ...). On by default; {@code wheelshift.scheduling.enabled=false} switches them off, which the
 * integration tests do so that no job changes data underneath a test (tests call the jobs directly).
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "wheelshift.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
