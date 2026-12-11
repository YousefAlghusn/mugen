package com.mugen.notification.websocket;

import com.mugen.shared.auth.RevocationKeys;
import com.mugen.shared.auth.TokenClaims;
import com.mugen.web.error.ForbiddenException;
import com.mugen.web.error.TokenInvalidException;
import com.mugen.web.error.TokenRevokedException;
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

/**
 * Authenticates a STOMP session on CONNECT and keeps every later frame to the caller's own queue.
 * <p>
 * The gateway sees only the upgrade, which a browser cannot put a header on, so the
 * token arrives on CONNECT and this is the only check of it, revocation included. Only
 * on CONNECT: an open socket outlives its token and a later revocation until it closes.
 */
@Slf4j
@Component
public class StompAuthenticationInterceptor implements ChannelInterceptor {

    private static final String BEARER = "Bearer ";
    /** What a client may subscribe to: its own queues, resolved per user by Spring. */
    private static final String OWN_QUEUES = "/user/queue/";

    private final JwtDecoder jwtDecoder;
    private final JwtAuthenticationConverter jwtAuthenticationConverter;
    private final StringRedisTemplate redis;

    public StompAuthenticationInterceptor(JwtDecoder jwtDecoder,
                                          JwtAuthenticationConverter jwtAuthenticationConverter,
                                          StringRedisTemplate redis) {
        this.jwtDecoder = jwtDecoder;
        this.jwtAuthenticationConverter = jwtAuthenticationConverter;
        this.redis = redis;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }
        switch (accessor.getCommand()) {
            case CONNECT, STOMP -> accessor.setUser(authenticate(accessor));
            case SUBSCRIBE -> checkSubscription(accessor);
            case SEND -> refuse(accessor, "Clients do not send messages here.");
            default -> {
                // DISCONNECT, UNSUBSCRIBE, ACK, NACK: nothing to authorize.
            }
        }
        return message;
    }

    private AbstractAuthenticationToken authenticate(StompHeaderAccessor accessor) {
        String authorization = accessor.getFirstNativeHeader(HttpHeaders.AUTHORIZATION);
        if (authorization == null || !authorization.startsWith(BEARER)) {
            log.warn("Refused a STOMP connect without a bearer token stompSessionId={}", accessor.getSessionId());
            throw invalidToken();
        }
        Jwt token;
        try {
            token = jwtDecoder.decode(authorization.substring(BEARER.length()));
        } catch (JwtException ex) {
            // The type only: the message is built from the token and may quote it.
            log.warn("Refused a STOMP connect with an invalid token stompSessionId={} reason={}",
                    accessor.getSessionId(), ex.getClass().getSimpleName());
            throw invalidToken();
        }
        String sessionId = token.getClaimAsString(TokenClaims.SESSION_ID);
        if (sessionId == null) {
            log.warn("Refused a STOMP connect with a token carrying no session stompSessionId={} userId={}",
                    accessor.getSessionId(), token.getSubject());
            throw invalidToken();
        }
        // No fallback: a Redis outage fails closed, and StompErrorHandler logs it at ERROR.
        Boolean revoked = redis.hasKey(RevocationKeys.forSession(sessionId));
        if (revoked == null) {
            throw new IllegalStateException("Redis gave no answer to the revocation lookup");
        }
        if (revoked) {
            log.warn("Refused a STOMP connect on a revoked session sessionId={} stompSessionId={}", sessionId, accessor.getSessionId());
            throw new TokenRevokedException();
        }
        log.debug("STOMP session authenticated userId={} stompSessionId={}", token.getSubject(), accessor.getSessionId());
        return jwtAuthenticationConverter.convert(token);
    }

    private void checkSubscription(StompHeaderAccessor accessor) {
        if (accessor.getUser() == null) {
            log.warn("Refused a STOMP subscribe on an unauthenticated session stompSessionId={}", accessor.getSessionId());
            throw invalidToken();
        }
        String destination = accessor.getDestination();
        if (destination == null || !destination.startsWith(OWN_QUEUES)) {
            refuse(accessor, "Subscriptions are limited to the caller's own queues.");
        }
    }

    private static void refuse(StompHeaderAccessor accessor, String reason) {
        log.warn("Refused a STOMP frame command={} destination={} stompSessionId={} userId={}",
                accessor.getCommand(), accessor.getDestination(), accessor.getSessionId(),
                accessor.getUser() == null ? null : accessor.getUser().getName());
        throw new ForbiddenException(reason);
    }

    private static TokenInvalidException invalidToken() {
        return new TokenInvalidException("Access token is missing, expired or not valid.");
    }
}
