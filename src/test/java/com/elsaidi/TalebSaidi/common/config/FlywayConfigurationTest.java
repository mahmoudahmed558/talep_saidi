package com.elsaidi.TalebSaidi.common.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class FlywayConfigurationTest {

    private static final Pattern VERSIONED_MIGRATION_PATTERN = Pattern.compile("^V\\d{3}__[a-z0-9_]+\\.sql$");
    private static final Pattern REPEATABLE_MIGRATION_PATTERN = Pattern.compile("^R__[a-z0-9_]+\\.sql$");

    @Test
    @DisplayName("db/migration directory must exist in classpath resources and be tracked")
    void dbMigrationDirectory_mustExistInClasspath() {
        Path migrationDir = Path.of("src/main/resources/db/migration");
        assertThat(migrationDir).exists().isDirectory();
    }

    @Test
    @DisplayName("application.yml must strictly configure Flyway security and validation properties")
    @SuppressWarnings("unchecked")
    void applicationYml_shouldConfigureFlywayCorrectly() throws IOException {
        Path ymlPath = Path.of("src/main/resources/application.yml");
        assertThat(ymlPath).exists();

        Yaml yaml = new Yaml();
        Map<String, Object> root;
        try (InputStream in = Files.newInputStream(ymlPath)) {
            root = yaml.load(in);
        }

        assertThat(root).containsKey("spring");
        Map<String, Object> spring = (Map<String, Object>) root.get("spring");
        assertThat(spring).containsKey("flyway");

        Map<String, Object> flyway = (Map<String, Object>) spring.get("flyway");
        assertThat(flyway.get("enabled")).isEqualTo(true);
        assertThat(flyway.get("baseline-on-migrate")).isEqualTo(true);
        assertThat(flyway.get("baseline-version")).isEqualTo(0);
        assertThat(flyway.get("locations")).isEqualTo("classpath:db/migration");
        assertThat(flyway.get("validate-on-migrate")).isEqualTo(true);
        assertThat(flyway.get("clean-disabled")).isEqualTo(true);
        assertThat(flyway.get("out-of-order")).isEqualTo(false);
    }

    @Test
    @DisplayName("Any SQL files in db/migration must strictly match Flyway V{000}__*.sql or R__*.sql pattern")
    void allMigrationFiles_mustFollowStrictNamingConvention() throws IOException {
        Path migrationDir = Path.of("src/main/resources/db/migration");

        try (Stream<Path> stream = Files.list(migrationDir)) {
            stream.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".sql"))
                    .forEach(sqlFile -> {
                        String fileName = sqlFile.getFileName().toString();
                        boolean matches = VERSIONED_MIGRATION_PATTERN.matcher(fileName).matches()
                                || REPEATABLE_MIGRATION_PATTERN.matcher(fileName).matches();

                        assertThat(matches)
                                .as("Migration script `%s` must strictly follow V000__name.sql pattern", fileName)
                                .isTrue();
                    });
        }
    }

    @Test
    @DisplayName("docker-compose.yml must configure postgres:18-alpine and official v18 volume mount /var/lib/postgresql")
    void dockerCompose_shouldConfigurePostgres18AndCorrectVolume() throws IOException {
        Path composePath = Path.of("docker-compose.yml");
        assertThat(composePath).exists();

        String composeContent = Files.readString(composePath);
        assertThat(composeContent).contains("image: postgres:18-alpine");
        assertThat(composeContent).contains("- postgres_data:/var/lib/postgresql");
        assertThat(composeContent).doesNotContain("- postgres_data:/var/lib/postgresql/data");
    }

    @Test
    @DisplayName("FLYWAY_MIGRATION_POLICY.md must document versioning, immutability, and zero-downtime rules")
    void flywayPolicyDocumentation_mustExistAndCoverCoreRules() throws IOException {
        Path policyPath = Path.of("docs/FLYWAY_MIGRATION_POLICY.md");
        assertThat(policyPath).exists();

        String content = Files.readString(policyPath);
        assertThat(content).contains("V001__identity.sql");
        assertThat(content).contains("V002__catalog.sql");
        assertThat(content).contains("V003__enrollment_learning.sql");
        assertThat(content).contains("V004__assessment.sql");
        assertThat(content).contains("V005__platform.sql");
        assertThat(content).contains("V006__exam_freeze_and_tuning.sql");
        assertThat(content).contains("baseline-on-migrate");
        assertThat(content).contains("validate-on-migrate");
        assertThat(content).contains("clean-disabled");
    }
}
