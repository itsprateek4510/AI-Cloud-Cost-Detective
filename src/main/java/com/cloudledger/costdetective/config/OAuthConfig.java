package com.cloudledger.costdetective.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;

import java.util.List;

/**
 * Google is optional. The rest of the application (health checks, API docs,
 * development login) must start even when OAuth credentials are absent, so an
 * empty repository is registered instead of failing bean validation.
 */
@Configuration
public class OAuthConfig {

    @Bean
    ClientRegistrationRepository clientRegistrationRepository(AppProperties properties) {
        if (!properties.googleConfigured()) {
            // InMemoryClientRegistrationRepository rejects an empty list, but the
            // API must still start for health checks, docs and development login.
            return registrationId -> null;
        }
        ClientRegistration google = ClientRegistration.withRegistrationId("google")
                .clientId(properties.getGoogleClientId())
                .clientSecret(properties.getGoogleClientSecret())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri(properties.appBaseUrl() + "/auth/google/callback")
                .scope("openid", "email", "profile")
                .authorizationUri("https://accounts.google.com/o/oauth2/v2/auth")
                .tokenUri("https://oauth2.googleapis.com/token")
                .jwkSetUri("https://www.googleapis.com/oauth2/v3/certs")
                .issuerUri("https://accounts.google.com")
                .userInfoUri("https://openidconnect.googleapis.com/v1/userinfo")
                .userNameAttributeName(IdTokenClaimNames.SUB)
                .clientName("Google")
                .build();
        return new InMemoryClientRegistrationRepository(List.of(google));
    }
}
