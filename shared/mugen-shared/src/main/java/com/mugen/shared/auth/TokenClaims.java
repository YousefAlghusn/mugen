package com.mugen.shared.auth;

/**
 * Names of the claims mugen-auth puts in its tokens — the contract between the one
 * service that mints them and every service that reads them.
 */
public final class TokenClaims {

    /** {@link TokenType#ACCESS} or {@link TokenType#REFRESH}; on every token. */
    public static final String TYPE = "type";

    /** The session the token belongs to; on both token types. */
    public static final String SESSION_ID = "sessionId";

    /** Role names, as granted when the token was minted; access tokens only. */
    public static final String ROLES = "roles";

    /** The session's token version at issue; refresh tokens only. */
    public static final String VERSION = "version";

    private TokenClaims() {
    }
}
