package com.mugen.web.security;

import com.mugen.shared.auth.TokenClaims;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.UUID;

/**
 * Reads the caller's identity out of a verified access token.
 * <p>
 * Every value here comes from a token whose signature, issuer, expiry and type
 * have already been checked by the resource server — by the time a controller sees
 * the {@link Jwt}, these claims are trustworthy.
 */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static UUID userId(Jwt token) {
        return UUID.fromString(token.getSubject());
    }

    public static UUID sessionId(Jwt token) {
        return UUID.fromString(token.getClaimAsString(TokenClaims.SESSION_ID));
    }

    public static List<String> roles(Jwt token) {
        List<String> roles = token.getClaimAsStringList(TokenClaims.ROLES);
        return roles == null ? List.of() : roles;
    }
}
