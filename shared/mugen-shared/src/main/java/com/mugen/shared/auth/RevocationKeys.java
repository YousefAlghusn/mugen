package com.mugen.shared.auth;

import java.util.UUID;

/**
 * The Redis key that marks a session revoked: written by mugen-auth, read by the gateway
 * and by mugen-auth itself. One definition, because a mismatch fails silently open.
 */
public final class RevocationKeys {

    private static final String PREFIX = "mugen:auth:revoked-session:";

    private RevocationKeys() {
    }

    public static String forSession(UUID sessionId) {
        return PREFIX + sessionId;
    }

    /** For a session id read straight off a token, before anything has parsed it. */
    public static String forSession(String sessionId) {
        return PREFIX + sessionId;
    }
}
