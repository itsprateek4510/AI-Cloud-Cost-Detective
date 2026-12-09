package com.cloudledger.costdetective.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;


import static org.assertj.core.api.Assertions.assertThat;

class OAuthConfigTest {

    @Test
    void usesThePythonCompatibleCallbackAndOidcScopes() {
        AppProperties properties = new AppProperties();
        properties.setGoogleClientId("client-id");
        properties.setGoogleClientSecret("client-secret");
        properties.setAppBaseUrl("https://cost.example.test/");

        ClientRegistrationRepository repository = new OAuthConfig().clientRegistrationRepository(properties);
        ClientRegistration registration = repository.findByRegistrationId("google");

        assertThat(registration).isNotNull();
        assertThat(registration.getRedirectUri())
                .isEqualTo("https://cost.example.test/auth/google/callback");
        assertThat(registration.getScopes()).containsExactlyInAnyOrder("openid", "email", "profile");
        assertThat(registration.getProviderDetails().getIssuerUri()).isEqualTo("https://accounts.google.com");
    }

    @Test
    void startsWithoutGoogleCredentials() {
        AppProperties properties = new AppProperties();
        properties.setJwtSecret("test-only-secret-0123456789abcdef-0123456789");
        properties.setGoogleClientId("");
        properties.setGoogleClientSecret("");

        ClientRegistrationRepository repository = new OAuthConfig().clientRegistrationRepository(properties);

        assertThat(repository.findByRegistrationId("google")).isNull();
    }
}
