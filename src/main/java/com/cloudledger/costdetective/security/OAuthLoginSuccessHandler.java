package com.cloudledger.costdetective.security;

import com.cloudledger.costdetective.config.AppProperties;
import com.cloudledger.costdetective.service.AuthService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Component
public class OAuthLoginSuccessHandler implements AuthenticationSuccessHandler {

    private final AuthService authService;
    private final JwtService jwtService;
    private final AppProperties properties;
    private final ObjectMapper objectMapper;
    private final SecureRandom random = new SecureRandom();

    public OAuthLoginSuccessHandler(AuthService authService, JwtService jwtService,
                                    AppProperties properties, ObjectMapper objectMapper) {
        this.authService = authService;
        this.jwtService = jwtService;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        HttpSession session = request.getSession(false);
        boolean popup = session != null && Boolean.TRUE.equals(session.getAttribute("frontend_login"));
        if (session != null) {
            session.invalidate();
        }

        if (!(authentication.getPrincipal() instanceof OidcUser user)) {
            writeError(response, 401, "A verified Google email is required");
            return;
        }
        String subject = user.getSubject();
        String email = user.getEmail();
        Object verified = user.getClaim("email_verified");
        boolean emailVerified = Boolean.TRUE.equals(verified) || "true".equals(String.valueOf(verified));
        if (subject == null || subject.isBlank() || email == null || email.isBlank() || !emailVerified) {
            writeError(response, 401, "A verified Google email is required");
            return;
        }
        try {
            authService.requirePilotAccess(email);
        } catch (RuntimeException ex) {
            writeError(response, 403, ex.getMessage());
            return;
        }
        Long userId = authService.findOrCreateUser(subject, email);
        String token = jwtService.createAccessToken(userId, false);

        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Pragma", "no-cache");
        if (popup) {
            writePopup(response, token);
        } else {
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            objectMapper.writeValue(response.getOutputStream(), Map.of(
                    "access_token", token,
                    "token_type", "bearer",
                    "expires_in", 3600));
        }
    }

    private void writePopup(HttpServletResponse response, String token) throws IOException {
        byte[] nonceBytes = new byte[24];
        random.nextBytes(nonceBytes);
        String nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(nonceBytes);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "cost-detective-auth");
        payload.put("access_token", token);
        String payloadJson = objectMapper.writeValueAsString(payload);
        String originJson = objectMapper.writeValueAsString(properties.frontendOrigin());

        String html = "<!doctype html><title>Signed in</title>"
                + "<p>Signed in. You can close this window.</p>"
                + "<script nonce=\"" + nonce + "\">if (window.opener) { window.opener.postMessage("
                + payloadJson + ", " + originJson + "); window.close(); }</script>";

        response.setContentType("text/html;charset=UTF-8");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("Content-Security-Policy",
                "default-src 'none'; script-src 'nonce-" + nonce + "'; frame-ancestors 'none'");
        response.getOutputStream().write(html.getBytes(StandardCharsets.UTF_8));
    }

    private void writeError(HttpServletResponse response, int status, String detail) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader("Cache-Control", "no-store");
        objectMapper.writeValue(response.getOutputStream(), Map.of("detail", detail));
    }
}
