package com.mediq.auth;

import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * The authenticated caller, extracted from the verified JWT.
 * Controllers receive this instead of trusting any user id sent by the client.
 */
public record CurrentUser(Long id, Role role) {
    public static CurrentUser from(Authentication authentication) {
        Jwt jwt = (Jwt) authentication.getPrincipal();
        return new CurrentUser(Long.valueOf(jwt.getSubject()), Role.valueOf(jwt.getClaimAsString("role")));
    }

    public boolean isAdmin() { return role == Role.ADMIN; }
    public boolean isDoctor() { return role == Role.DOCTOR; }
    public boolean isPatient() { return role == Role.PATIENT; }
}
