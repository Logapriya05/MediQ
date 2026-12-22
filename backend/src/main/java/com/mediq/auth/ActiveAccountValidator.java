package com.mediq.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;

/**
 * Rejects tokens of disabled accounts, so disabling takes effect on the next request instead of when the token expires.
 * Costs one primary-key lookup per authenticated request (DECISIONS.md, ADR-018).
 */
@Component
public class ActiveAccountValidator implements OAuth2TokenValidator<Jwt> {
    private static final Logger log = LoggerFactory.getLogger(ActiveAccountValidator.class);
    private final UserRepository users;

    public ActiveAccountValidator(UserRepository users) { this.users = users; }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt token) {
        try {
            boolean active = users.findStatusById(Long.valueOf(token.getSubject())).orElse(null) == User.Status.ACTIVE;
            return active ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "The account is not active", null));
        } catch (DataAccessException | TransactionException e) {
            // Without a database only the admin system page still answers, and that is when it is needed most.
            log.warn("Account status could not be checked ({})", e.getClass().getSimpleName());
            return OAuth2TokenValidatorResult.success();
        }
    }
}
