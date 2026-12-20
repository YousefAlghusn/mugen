package com.mugen.notification.websocket;

import com.mugen.shared.auth.RevocationKeys;
import com.mugen.shared.auth.TokenClaims;
import com.mugen.web.error.ForbiddenException;
import com.mugen.web.error.TokenInvalidException;
import com.mugen.web.error.TokenRevokedException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * Authenticates a STOMP session on CONNECT and limits it to the caller's own notifications.
 * <p>
 * The gateway sees only the upgrade, which a browser cannot put a header on, so this is
 * the only check of the token, revocation included. {@link StompErrorHandler} logs refusals.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StompAuthenticationInterceptor implements ChannelInterceptor {

    private static final String BEARER = "Bearer ";
    private static final String NOTIFICATIONS = "/user/queue/notifications";

    private final JwtDecoder jwtDecoder;
    private final JwtAuthenticationConverter jwtAuthenticationConverter;
    private final StringRedisTemplate redis;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        // Spring's own messages, heartbeats included, carry no STOMP command.
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }
        switch (accessor.getCommand()) {
            case CONNECT, STOMP -> accessor.setUser(authenticate(accessor));
            case SUBSCRIBE -> checkSubscription(accessor);
            case UNSUBSCRIBE, ACK, NACK, DISCONNECT -> {
                // Nothing to authorize.
            }
            // MESSAGE as well as SEND: Spring would deliver either to the user it names.
            default -> throw new ForbiddenException("Clients do not send messages here.");
        }
        return message;
    }

    private AbstractAuthenticationToken authenticate(StompHeaderAccessor accessor) {
        String authorization = accessor.getFirstNativeHeader(HttpHeaders.AUTHORIZATION);
        if (authorization == null || !authorization.startsWith(BEARER)) {
            throw invalidToken();
        }
        Jwt token = decode(authorization.substring(BEARER.length()), accessor.getSessionId());
        String sessionId = token.getClaimAsString(TokenClaims.SESSION_ID);
        if (sessionId == null) {
            throw invalidToken();
        }
        if (isRevoked(sessionId)) {
            log.debug("Session is revoked userId={} sessionId={} stompSessionId={}",
                    token.getSubject(), sessionId, accessor.getSessionId());
            throw new TokenRevokedException();
        }
        log.debug("STOMP session authenticated userId={} sessionId={} stompSessionId={}",
                token.getSubject(), sessionId, accessor.getSessionId());
        return jwtAuthenticationConverter.convert(token);
    }

    private Jwt decode(String token, String stompSessionId) {
        try {
            return jwtDecoder.decode(token);
        } catch (JwtException ex) {
            // The type only: the message is built from the token and may quote it.
            log.debug("Access token did not verify stompSessionId={} reason={}", stompSessionId, ex.getClass().getSimpleName());
            throw invalidToken();
        }
    }

    /** Fails closed: neither a Redis outage nor a null answer counts as "not revoked". */
    private boolean isRevoked(String sessionId) {
        return Objects.requireNonNull(redis.hasKey(RevocationKeys.forSession(sessionId)),
                "Redis gave no answer to the revocation lookup");
    }

    private static void checkSubscription(StompHeaderAccessor accessor) {
        if (accessor.getUser() == null) {
            throw invalidToken();
        }
        // Equal, not a prefix: the broker matches a destination as a pattern, and one with a
        // regex in it would read every user's queue.
        if (!NOTIFICATIONS.equals(accessor.getDestination())) {
            throw new ForbiddenException("The only subscription is " + NOTIFICATIONS + ".");
        }
    }

    private static TokenInvalidException invalidToken() {
        return new TokenInvalidException("Access token is missing, expired or not valid.");
    }
}
