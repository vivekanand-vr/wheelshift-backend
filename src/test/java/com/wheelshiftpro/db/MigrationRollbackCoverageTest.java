package com.wheelshiftpro.db;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CONTRIBUTING.md: every migration has a matching {@code db/rollbacks/rollback_V{n}.sql} (issue 034). Enforced for
 * V20, V23 and every migration from V27 on (older ones predate the rule; V9, V15 and V26 have rollbacks too).
 */
@DisplayName("Every migration from V27 has a rollback script")
class MigrationRollbackCoverageTest {

    private static final Path MIGRATIONS = Paths.get("src/main/resources/db/migration");
    private static final Path ROLLBACKS = Paths.get("src/main/resources/db/rollbacks");
    private static final Pattern VERSION = Pattern.compile("^V(\\d+)__.*\\.sql$");
    private static final int FIRST_ENFORCED = 27;
    private static final Set<Integer> ALSO_REQUIRED = Set.of(20, 23);

    @Test
    void rollbacksExist() throws IOException {
        Set<Integer> missing = new TreeSet<>();
        try (Stream<Path> files = Files.list(MIGRATIONS)) {
            files.map(p -> VERSION.matcher(p.getFileName().toString()))
                    .filter(Matcher::matches)
                    .map(m -> Integer.parseInt(m.group(1)))
                    .filter(v -> v >= FIRST_ENFORCED || ALSO_REQUIRED.contains(v))
                    .filter(v -> !Files.exists(ROLLBACKS.resolve("rollback_V" + v + ".sql")))
                    .forEach(missing::add);
        }
        assertThat(missing).as("migrations without db/rollbacks/rollback_V{n}.sql").isEmpty();
    }
}
