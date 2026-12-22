package com.mediq.common;

import org.springframework.http.HttpMethod;
import org.springframework.util.AntPathMatcher;

import java.util.List;
import java.util.Map;

/** API endpoints that need no token. Used by SecurityConfig and by the API description, so the two cannot disagree. */
public final class SecurityRules {
    private SecurityRules() {}

    public static final Map<HttpMethod, List<String>> PUBLIC = Map.of(
            // Webhooks are authenticated by the provider's signature, not by a user token.
            HttpMethod.POST, List.of("/api/v1/auth/**", "/api/v1/payments/webhooks/**"),
            HttpMethod.GET, List.of("/api/v1/specialties", "/api/v1/doctors", "/api/v1/doctors/**"));

    public static boolean isPublic(HttpMethod method, String path) {
        AntPathMatcher matcher = new AntPathMatcher();
        return PUBLIC.getOrDefault(method, List.of()).stream().anyMatch(p -> matcher.match(p, path));
    }
}
