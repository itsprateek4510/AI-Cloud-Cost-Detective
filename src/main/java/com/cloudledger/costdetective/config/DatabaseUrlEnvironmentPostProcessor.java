package com.cloudledger.costdetective.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Managed Postgres providers (Render, Railway, Heroku, Fly) hand out a single
 * DATABASE_URL of the form postgres://user:password@host:port/database, which
 * the JDBC driver cannot take as-is. When that variable is present and no
 * explicit spring.datasource.url is configured, this translates it into the
 * pieces Spring Boot expects. JDBC_DATABASE_URL keeps working unchanged.
 */
public class DatabaseUrlEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    private static final String JDBC_PREFIX = "jdbc:postgresql://";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String raw = environment.getProperty("DATABASE_URL");
        if (raw == null || raw.isBlank() || environment.getProperty("spring.datasource.url") != null) {
            return;
        }
        if (raw.startsWith(JDBC_PREFIX)) {
            return;
        }
        if (!raw.startsWith("postgres://") && !raw.startsWith("postgresql://")) {
            return;
        }

        URI uri = URI.create(raw.replaceFirst("^postgres://", "postgresql://"));
        if (uri.getHost() == null) {
            throw new IllegalStateException("DATABASE_URL must contain a host");
        }

        int port = uri.getPort() == -1 ? 5432 : uri.getPort();
        String database = uri.getPath() == null ? "" : uri.getPath().replaceFirst("^/", "");
        StringBuilder jdbc = new StringBuilder(JDBC_PREFIX)
                .append(uri.getHost()).append(':').append(port).append('/').append(database);
        if (uri.getQuery() != null && !uri.getQuery().isBlank()) {
            jdbc.append('?').append(uri.getQuery());
        }

        Map<String, Object> properties = new HashMap<>();
        properties.put("spring.datasource.url", jdbc.toString());
        String userInfo = uri.getUserInfo();
        if (userInfo != null && !userInfo.isBlank()) {
            int separator = userInfo.indexOf(':');
            String username = separator < 0 ? userInfo : userInfo.substring(0, separator);
            String password = separator < 0 ? null : userInfo.substring(separator + 1);
            properties.put("spring.datasource.username", URLDecoder.decode(username, StandardCharsets.UTF_8));
            if (password != null) {
                properties.put("spring.datasource.password", URLDecoder.decode(password, StandardCharsets.UTF_8));
            }
        }
        environment.getPropertySources().addFirst(new MapPropertySource("databaseUrl", properties));
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
