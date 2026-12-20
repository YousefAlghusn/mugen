package com.mugen.notification.integration;

import com.mugen.notification.support.Tokens;
import com.mugen.shared.auth.RevocationKeys;
import com.mugen.shared.error.ErrorCode;
import com.mugen.test.IntegrationTest;
import com.mugen.web.error.ForbiddenException;
import com.mugen.web.error.TokenInvalidException;
import com.mugen.web.error.TokenRevokedException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompDecoder;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.ExecutorSubscribableChannel;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.messaging.StompSubProtocolHandler;
import org.springframework.web.socket.messaging.SubProtocolHandler;
import org.springframework.web.socket.messaging.SubProtocolWebSocketHandler;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Who may open a STOMP session, what it may listen to, and what a refused client is told.
 * Everything below the socket is the wired one: interceptor, decoder, revocation lookup.
 */
@IntegrationTest
class StompSecurityTest {

    @Autowired private Tokens tokens;
    @Autowired private StringRedisTemplate redis;
    @Autowired private MockMvc mvc;
    @Autowired @Qualifier("clientInboundChannel") private MessageChannel clientInbound;
    @Autowired @Qualifier("subProtocolWebSocketHandler") private WebSocketHandler webSocketHandler;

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

        /** Without a session there is nothing to look revocation up by, so the check would silently pass. */
        @Test
        void withATokenCarryingNoSessionIsRefused() {
            String token = tokens.accessToken().withoutSession().value();

            assertThatThrownBy(() -> clientInbound.send(connect("Bearer " + token)))
                    .hasRootCauseInstanceOf(TokenInvalidException.class);
        }

        /** The gateway never sees STOMP frames, so this is the only place a revoked session is stopped. */
        @Test
        void withARevokedSessionIsRefused() {
            Tokens.Token token = tokens.accessToken();
            revoke(token);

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

        /** The assertion is that send does not throw: the case that must still pass. */
        @Test
        void toTheCallersOwnQueueIsAllowed() {
            clientInbound.send(subscribe("/user/queue/notifications", connectedUser()));
        }

        /**
         * A broker destination skips the per-user resolution that keeps queues private, and the
         * broker matches a subscription as a pattern: the regex one reads every user's queue.
         */
        @ParameterizedTest
        @ValueSource(strings = {
                "/queue/notifications-user0a1b2c",
                "/topic/anything",
                "/user/topic/anything",
                "/user/queue/**",
                "/user/queue/{x:.*)|(.*}",
                "/user/queue/notifications{x:.*)|(.*}"})
        void toAnythingElseIsRefused(String destination) {
            assertThatThrownBy(() -> clientInbound.send(subscribe(destination, connectedUser())))
                    .hasRootCauseInstanceOf(ForbiddenException.class);
        }
    }

    /** The assertion is that send does not throw: refusing one of these closes a healthy client's socket. */
    @ParameterizedTest
    @EnumSource(names = {"UNSUBSCRIBE", "ACK", "NACK", "DISCONNECT"})
    void theRestOfAClientsSessionIsAllowed(StompCommand command) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setSessionId(UUID.randomUUID().toString());
        accessor.setSubscriptionId("sub-0");
        accessor.setUser(connectedUser());

        clientInbound.send(MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders()));
    }

    /** Spring's parser takes any command from a client, and delivers a MESSAGE to whichever user it names. */
    @ParameterizedTest
    @EnumSource(mode = EnumSource.Mode.EXCLUDE,
            names = {"CONNECT", "STOMP", "SUBSCRIBE", "UNSUBSCRIBE", "ACK", "NACK", "DISCONNECT"})
    void anyOtherCommandFromAClientIsRefused(StompCommand command) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setSessionId(UUID.randomUUID().toString());
        accessor.setDestination("/user/" + UUID.randomUUID() + "/queue/notifications");
        accessor.setUser(connectedUser());

        assertThatThrownBy(() -> clientInbound.send(MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders())))
                .hasRootCauseInstanceOf(ForbiddenException.class);
    }

    /** Raw text through Spring's protocol handler, so the reply is what a client reads off the socket. */
    @Nested
    @ExtendWith(OutputCaptureExtension.class)
    class ErrorFrame {

        /** The client tells "refresh and reconnect" from "sign in again" by this code alone. */
        @Test
        void tellsARefusedClientWhy() throws Exception {
            Tokens.Token token = tokens.accessToken();
            revoke(token);

            StompHeaderAccessor error = replyTo("CONNECT\nAuthorization:Bearer " + token.value() + "\n\n\0");

            assertThat(error.getFirstNativeHeader("code")).isEqualTo(ErrorCode.TOKEN_REVOKED.name());
        }

        /** Each fails in a different place in Spring, with a different exception type. */
        @ParameterizedTest
        @ValueSource(strings = {
                "CONNECT\nno colon here\n\n",
                "NOT-A-COMMAND\n\n",
                "SEND\ncontent-type:nonsense\n\n",
                "CONNECT\nheart-beat:a,b\n\n",
                "SUBSCRIBE\nid:before-connect\ndestination:/user/queue/notifications\n\n"})
        void blamesTheClientForABadFrame(String frame) throws Exception {
            StompHeaderAccessor error = replyTo(frame + "\0");

            assertThat(error.getFirstNativeHeader("code")).isEqualTo(ErrorCode.MALFORMED_REQUEST.name());
        }

        @Test
        void carriesTheIdOfItsLogLine(CapturedOutput output) throws Exception {
            StompHeaderAccessor error = replyTo("CONNECT\n\n\0");

            assertThat(output).contains("errorId=" + error.getFirstNativeHeader("errorId"));
        }

        /** Spring's parser quotes the line it could not read, and that line can be the token. */
        @ParameterizedTest
        @ValueSource(strings = {"CONNECT\nAuthorization Bearer ", "Authorization:Bearer "})
        void keepsATokenInABadFrameFromTheLogAndTheClient(String frameUpToTheToken, CapturedOutput output) throws Exception {
            String token = tokens.accessToken().value();

            String reply = rawReplyTo(frameUpToTheToken + token + "\n\n\0", clientInbound);

            assertThat(output).doesNotContain(token);
            assertThat(reply).doesNotContain(token);
        }

        /** Spring's wrapper prints the failed frame, headers included, so an outage would log every token. */
        @Test
        void leavesTheTokenOutOfTheLogWhenTheServiceFails(CapturedOutput output) throws Exception {
            String token = tokens.accessToken().value();
            ExecutorSubscribableChannel failing = new ExecutorSubscribableChannel();
            failing.addInterceptor(new ChannelInterceptor() {
                @Override
                public Message<?> preSend(Message<?> message, MessageChannel channel) {
                    throw new RedisConnectionFailureException("Redis is down");
                }
            });

            rawReplyTo("CONNECT\nAuthorization:Bearer " + token + "\n\n\0", failing);

            assertThat(output).contains("Redis is down").doesNotContain(token);
        }

        private StompHeaderAccessor replyTo(String frame) throws Exception {
            byte[] reply = rawReplyTo(frame, clientInbound).getBytes(StandardCharsets.UTF_8);
            return StompHeaderAccessor.wrap(new StompDecoder().decode(ByteBuffer.wrap(reply)).getFirst());
        }

        private String rawReplyTo(String frame, MessageChannel channel) throws Exception {
            WebSocketSession session = mock(WebSocketSession.class);
            when(session.getId()).thenReturn(UUID.randomUUID().toString());
            stompProtocol().afterSessionStarted(session, channel);

            stompProtocol().handleMessageFromClient(session, new TextMessage(frame), channel);

            ArgumentCaptor<TextMessage> reply = ArgumentCaptor.forClass(TextMessage.class);
            verify(session).sendMessage(reply.capture());
            return reply.getValue().getPayload();
        }

        private SubProtocolHandler stompProtocol() {
            return ((SubProtocolWebSocketHandler) webSocketHandler).getProtocolHandlers().stream()
                    .filter(StompSubProtocolHandler.class::isInstance)
                    .findFirst()
                    .orElseThrow();
        }
    }

    /** A browser cannot put a header on the upgrade; the token arrives on CONNECT instead. */
    @Test
    void theHandshakeIsReachedWithoutABearerHeader() throws Exception {
        // 400 is the handshake handler's answer to a GET that asks for no upgrade: it ran.
        mvc.perform(get("/ws"))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isEqualTo(400));
    }

    private void revoke(Tokens.Token token) {
        redis.opsForValue().set(RevocationKeys.forSession(token.sessionId()), "1", Duration.ofMinutes(1));
    }

    private Principal connectedUser() {
        Message<byte[]> frame = connect("Bearer " + tokens.accessToken().value());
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
