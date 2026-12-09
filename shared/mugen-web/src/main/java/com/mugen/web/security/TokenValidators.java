package com.mugen.web.security;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;

/**
 * The checks every verifier of a mugen token makes, built in one place so a token refused
 * by the gateway is refused by every service and the reverse. Stack-neutral: the servlet
 * and reactive decoders both take an {@link OAuth2TokenValidator}.
 */
public final class TokenValidators {

    private TokenValidators() {
    }

    /**
     * Timestamps, issuer, and the {@code type} claim — without the last, a 30-day refresh
     * token would pass wherever an access token is expected, since both share a key.
     */
    public static OAuth2TokenValidator<Jwt> forType(String issuer, String tokenType) {
        return new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(),
                new JwtIssuerValidator(issuer),
                new TokenTypeValidator(tokenType));
    }
}
