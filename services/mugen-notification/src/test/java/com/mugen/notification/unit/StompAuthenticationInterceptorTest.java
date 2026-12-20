package com.mugen.notification.unit;

import com.mugen.notification.websocket.StompAuthenticationInterceptor;
import com.mugen.shared.auth.TokenClaims;
import com.mugen.test.UnitTest;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@UnitTest
class StompAuthenticationInterceptorTest {

    @Mock private JwtDecoder jwtDecoder;
    @Mock private JwtAuthenticationConverter jwtAuthenticationConverter;
    @Mock private StringRedisTemplate redis;
    @Mock private MessageChannel channel;
    @InjectMocks private StompAuthenticationInterceptor stompAuthenticationInterceptor;

    /** {@code hasKey} may answer null, and reading that as "not revoked" would let the session in. */
    @Test
    void connectIsRefusedWhenRedisGivesNoAnswer() {
        when(jwtDecoder.decode("token")).thenReturn(Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .claim(TokenClaims.SESSION_ID, "session")
                .build());
        when(redis.hasKey(anyString())).thenReturn(null);

        assertThatThrownBy(() -> stompAuthenticationInterceptor.preSend(connect(), channel))
                .isInstanceOf(NullPointerException.class);
    }

    private static Message<byte[]> connect() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setNativeHeader(HttpHeaders.AUTHORIZATION, "Bearer token");
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }
}
