package com.mugen.notification.integration;

import com.mugen.notification.support.Tokens;
import com.mugen.shared.auth.RevocationKeys;
import com.mugen.test.IntegrationTest;
import com.mugen.web.error.ForbiddenException;
import com.mugen.web.error.TokenInvalidException;
import com.mugen.web.error.TokenRevokedException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;

import java.security.Principal;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Who may open a STOMP session and what it may listen to. Frames go into the real
 * inbound channel, so the interceptor, the decoder and the revocation lookup are the
 * wired ones; what the socket transport adds on top is Spring's.
 */
@IntegrationTest
class StompSecurityTest {

    @Autowired private Tokens tokens;
    @Autowired private StringRedisTemplate redis;
    @Autowired private MockMvc mvc;
    @Autowired @Qualifier("clientInboundChannel") private MessageChannel clientInbound;

    @Nested
    class Connect {

        @Test
        void withoutATokenIsRefused() {
            assertThatThrownBy(() -> clientInbound.send(connect(null)))
                    .hasRootCauseInstanceOf(TokenInvalidException.class);
        }

        @Test
        void withARefreshTokenIsRefused() {
            String token = tokens.accessToken().asRefreshToken().value();

            assertThatThrownBy(() -> clientInbound.send(connect("Bearer " + token)))
                    .hasRootCauseInstanceOf(TokenInvalidException.class);
        }

        @Test
        void withATokenSignedByAStrangerIsRefused() {
            String token = tokens.accessToken().signedByAStranger().value();

            assertThatThrownBy(() -> clientInbound.send(connect("Bearer " + token)))
                    .hasRootCauseInstanceOf(TokenInvalidException.class);
        }

        /** The gateway never sees STOMP frames, so this is the only place a revoked session is stopped. */
        @Test
        void withARevokedSessionIsRefused() {
            Tokens.Token token = tokens.accessToken();
            redis.opsForValue().set(RevocationKeys.forSession(token.sessionId()), "1", Duration.ofMinutes(1));

            assertThatThrownBy(() -> clientInbound.send(connect("Bearer " + token.value())))
                    .hasRootCauseInstanceOf(TokenRevokedException.class);
        }

        @Test
        void withAnAccessTokenIdentifiesTheCallerForTheSession() {
            Tokens.Token token = tokens.accessToken();
            Message<byte[]> frame = connect("Bearer " + token.value());

            clientInbound.send(frame);

            Principal user = StompHeaderAccessor.getUser(frame.getHeaders());
            assertThat(user).isInstanceOf(JwtAuthenticationToken.class);
            assertThat(user.getName()).isEqualTo(token.userId().toString());
        }
    }

    @Nested
    class Subscribe {

        @Test
        void withoutAnIdentityIsRefused() {
            assertThatThrownBy(() -> clientInbound.send(subscribe("/user/queue/notifications", null)))
                    .hasRootCauseInstanceOf(TokenInvalidException.class);
        }

        @Test
        void toTheCallersOwnQueueIsAllowed() {
            clientInbound.send(subscribe("/user/queue/notifications", connectedUser()));
        }

        /** A broker destination read directly would bypass the per-user resolution that keeps queues private. */
        @Test
        void toABrokerDestinationDirectlyIsRefused() {
            assertThatThrownBy(() -> clientInbound.send(subscribe("/queue/notifications-user" + UUID.randomUUID(), connectedUser())))
                    .hasRootCauseInstanceOf(ForbiddenException.class);
            assertThatThrownBy(() -> clientInbound.send(subscribe("/topic/anything", connectedUser())))
                    .hasRootCauseInstanceOf(ForbiddenException.class);
        }
    }

    /** Nothing here takes messages from a client; a SEND is someone probing. */
    @Test
    void aClientSendIsRefused() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
        accessor.setSessionId(UUID.randomUUID().toString());
        accessor.setDestination("/app/anything");
        accessor.setUser(connectedUser());

        assertThatThrownBy(() -> clientInbound.send(MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders())))
                .hasRootCauseInstanceOf(ForbiddenException.class);
    }

    /** A browser cannot put a header on the upgrade; the token arrives on CONNECT instead. */
    @Test
    void theHandshakeIsNotRefusedForWantOfABearerHeader() throws Exception {
        int status = mvc.perform(get("/ws").header(HttpHeaders.ORIGIN, "http://localhost:4200"))
                .andReturn().getResponse().getStatus();

        assertThat(status).isNotIn(401, 403);
    }

    private Principal connectedUser() {
        Tokens.Token token = tokens.accessToken();
        Message<byte[]> frame = connect("Bearer " + token.value());
        clientInbound.send(frame);
        return StompHeaderAccessor.getUser(frame.getHeaders());
    }

    private static Message<byte[]> connect(String authorization) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setSessionId(UUID.randomUUID().toString());
        if (authorization != null) {
            accessor.setNativeHeader(HttpHeaders.AUTHORIZATION, authorization);
        }
        // Left mutable as the STOMP handler leaves it, so the interceptor's setUser lands on this frame.
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    private static Message<byte[]> subscribe(String destination, Principal user) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setSessionId(UUID.randomUUID().toString());
        accessor.setSubscriptionId("sub-0");
        accessor.setDestination(destination);
        if (user != null) {
            accessor.setUser(user);
        }
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }
}
