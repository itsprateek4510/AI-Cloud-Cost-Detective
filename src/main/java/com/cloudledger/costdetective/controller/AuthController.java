package com.cloudledger.costdetective.controller;

import com.cloudledger.costdetective.config.AppProperties;
import com.cloudledger.costdetective.exception.ApiException;
import com.cloudledger.costdetective.security.JwtService;
import com.cloudledger.costdetective.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AppProperties properties;
    private final AuthService authService;
    private final JwtService jwtService;

    public AuthController(AppProperties properties, AuthService authService, JwtService jwtService) {
        this.properties = properties;
        this.authService = authService;
        this.jwtService = jwtService;
    }

    @GetMapping("/google/login")
    public void googleLogin(@RequestParam(name = "popup", defaultValue = "0") String popup,
                            HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (!properties.googleConfigured()) {
            throw ApiException.unavailable("Google OAuth is not configured");
        }
        request.getSession(true).setAttribute("frontend_login", "1".equals(popup));
        response.sendRedirect("/oauth2/authorization/google");
    }

    @PostMapping("/dev/login")
    public ResponseEntity<Map<String, Object>> developmentLogin() {
        if (!properties.devAuthAllowed()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Development login is disabled");
        }
        authService.requirePilotAccess("developer@localhost.invalid");
        Long userId = authService.findOrCreateUser("dev:local", "developer@localhost.invalid");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("access_token", jwtService.createAccessToken(userId, true));
        body.put("token_type", "bearer");
        body.put("expires_in", null);
        body.put("development_only", true);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(body);
    }
}
