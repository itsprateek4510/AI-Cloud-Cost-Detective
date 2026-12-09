package com.cloudledger.costdetective.security;

import com.cloudledger.costdetective.config.AppProperties;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Component
public class JwtService {

    public static final String AUDIENCE = "cost-detective";

    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final AppProperties properties;

    public JwtService(AppProperties properties) {
        this.properties = properties;
        byte[] secret = properties.getJwtSecret().getBytes(StandardCharsets.UTF_8);
        if (secret.length < 32) {
            throw new IllegalStateException("JWT_SECRET must be at least 32 bytes");
        }
        SecretKey key = new SecretKeySpec(secret, "HmacSHA256");
        this.encoder = new NimbusJwtEncoder(new com.nimbusds.jose.jwk.source.ImmutableSecret<>(key));
        NimbusJwtDecoder nimbus = NimbusJwtDecoder.withSecretKey(key)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        OAuth2TokenValidator<Jwt> validators = new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(properties.appBaseUrl()),
                token -> {
                    List<String> audience = token.getAudience();
                    if (audience == null || !audience.contains(AUDIENCE)) {
                        return OAuth2TokenValidatorResult.failure(
                                new OAuth2Error("invalid_token", "The token audience is not " + AUDIENCE, null));
                    }
                    return OAuth2TokenValidatorResult.success();
                });
        nimbus.setJwtValidator(validators);
        this.decoder = nimbus;
    }

    public String createAccessToken(Long userId, boolean development) {
        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(properties.appBaseUrl())
                .subject(String.valueOf(userId))
                .audience(List.of(AUDIENCE))
                .issuedAt(now);
        if (development) {
            if (!properties.devAuthAllowed()) {
                throw new IllegalStateException("Development authentication is disabled");
            }
            claims.claim("dev", true);
        } else {
            claims.expiresAt(now.plus(Duration.ofHours(1)));
        }
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }

    public Jwt decode(String token) {
        return decoder.decode(token);
    }
}
