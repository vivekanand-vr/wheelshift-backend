package com.wheelshiftpro.it;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every Flyway migration applies to an empty MySQL 8, and the resulting schema passes Hibernate's
 * {@code ddl-auto=validate} (the context would not start otherwise).
 */
@DisplayName("Flyway migrations on MySQL")
class MigrationsIT extends IntegrationTestBase {

    @Autowired
    Flyway flyway;

    @Autowired
    Environment environment;

    @Test
    @DisplayName("all migrations are applied, none failed or pending, and they validate")
    void allApplied() {
        MigrationInfoService info = flyway.info();

        assertThat(info.pending()).isEmpty();
        assertThat(info.applied()).isNotEmpty()
                .allSatisfy(m -> assertThat(m.getState().isFailed()).as(m.getScript()).isFalse());
        MigrationVersion latest = Arrays.stream(info.all()).map(MigrationInfo::getVersion).filter(Objects::nonNull)
                .max(Comparator.naturalOrder()).orElseThrow();
        assertThat(info.current().getVersion()).isEqualTo(latest);
        assertThat(flyway.validateWithResult().validationSuccessful).isTrue();
    }

    @Test
    @DisplayName("Hibernate validated the migrated schema against the entities")
    void schemaValidated() {
        // The context started with this setting, so every entity matches a table built by the migrations
        assertThat(environment.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
        assertThat(environment.getProperty("spring.flyway.enabled")).isEqualTo("true");
    }

    @Test
    @DisplayName("the concurrency guards of V34 exist (version columns, one sale and one active reservation per vehicle)")
    void concurrencyConstraints() {
        List<String> versioned = jdbc.queryForList("""
                SELECT table_name FROM information_schema.columns
                WHERE table_schema = DATABASE() AND column_name = 'version'
                  AND table_name IN ('cars', 'motorcycles', 'reservations')""", String.class);
        assertThat(versioned).containsExactlyInAnyOrder("cars", "motorcycles", "reservations");

        List<String> uniques = jdbc.queryForList("""
                SELECT constraint_name FROM information_schema.table_constraints
                WHERE table_schema = DATABASE() AND constraint_type = 'UNIQUE'
                  AND constraint_name IN ('uk_sale_car', 'uk_sale_motorcycle', 'uk_reservation_active_vehicle')""",
                String.class);
        assertThat(uniques).containsExactlyInAnyOrder("uk_sale_car", "uk_sale_motorcycle", "uk_reservation_active_vehicle");
    }
}
