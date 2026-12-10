package com.cloudledger.costdetective.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.mock.env.MockEnvironment;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DatabaseUrlEnvironmentPostProcessorTest {

    private final DatabaseUrlEnvironmentPostProcessor processor = new DatabaseUrlEnvironmentPostProcessor();

    private MockEnvironment environment(Map<String, Object> values) {
        MockEnvironment environment = new MockEnvironment();
        values.forEach((key, value) -> environment.setProperty(key, String.valueOf(value)));
        return environment;
    }

    @Test
    void rewritesPostgresUrlIntoTenantPieces() {
        MockEnvironment environment = environment(Map.of(
                "DATABASE_URL", "postgres://app_user:s3cret%40word@db.internal:5433/costs?sslmode=require"));

        processor.postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://db.internal:5433/costs?sslmode=require");
        assertThat(environment.getProperty("spring.datasource.username")).isEqualTo("app_user");
        assertThat(environment.getProperty("spring.datasource.password")).isEqualTo("s3cret@word");
    }

    @Test
    void defaultsToTheStandardPortAndLeavesPasswordOut() {
        MockEnvironment environment = environment(Map.of(
                "DATABASE_URL", "postgresql://app_user@db.internal/costs"));

        processor.postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://db.internal:5432/costs");
        assertThat(environment.getProperty("spring.datasource.username")).isEqualTo("app_user");
        assertThat(environment.getProperty("spring.datasource.password")).isNull();
    }

    @Test
    void overridesTheLocalhostDefaultFromApplicationYml() {
        // application.yml always sets spring.datasource.url, so a provider URL has
        // to win over it or the app would try to reach its own container (this is
        // the bug that broke the first Render deploy).
        MockEnvironment environment = environment(Map.of(
                "DATABASE_URL", "postgres://app_user:s3cret@db.internal/costs",
                "spring.datasource.url", "jdbc:postgresql://localhost:5432/cost_detective"));

        processor.postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty("spring.datasource.url"))
                .isEqualTo("jdbc:postgresql://db.internal:5432/costs");
        assertThat(environment.getProperty("spring.datasource.username")).isEqualTo("app_user");
    }

    @Test
    void leavesAnExplicitJdbcDatabaseUrlAlone() {
        MockEnvironment environment = environment(Map.of(
                "DATABASE_URL", "postgres://provider:provider@db.internal/costs",
                "JDBC_DATABASE_URL", "jdbc:postgresql://explicit:5432/cost_detective"));

        processor.postProcessEnvironment(environment, new SpringApplication());

        // Nothing is written: application.yml resolves the explicit JDBC URL itself.
        assertThat(environment.getProperty("spring.datasource.url")).isNull();
        assertThat(environment.getProperty("spring.datasource.username")).isNull();
    }

    @Test
    void ignoresOtherSchemesAndMissingValues() {
        MockEnvironment mysql = environment(Map.of("DATABASE_URL", "mysql://user:pass@host/db"));
        processor.postProcessEnvironment(mysql, new SpringApplication());
        assertThat(mysql.getProperty("spring.datasource.url")).isNull();

        MockEnvironment empty = environment(Map.of());
        processor.postProcessEnvironment(empty, new SpringApplication());
        assertThat(empty.getProperty("spring.datasource.url")).isNull();
    }
}
