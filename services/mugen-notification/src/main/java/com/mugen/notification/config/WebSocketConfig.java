package com.mugen.notification.config;

import com.mugen.notification.websocket.StompAuthenticationInterceptor;
import com.mugen.notification.websocket.StompErrorHandler;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/** STOMP over {@code /ws}: an in-memory broker, and every inbound frame through the token check. */
@Configuration(proxyBeanMethods = false)
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final StompAuthenticationInterceptor stompAuthenticationInterceptor;
    private final StompErrorHandler stompErrorHandler;

    public WebSocketConfig(StompAuthenticationInterceptor stompAuthenticationInterceptor, StompErrorHandler stompErrorHandler) {
        this.stompAuthenticationInterceptor = stompAuthenticationInterceptor;
        this.stompErrorHandler = stompErrorHandler;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // Any origin: the identity is a token sent on CONNECT, never a cookie, so a hostile
        // page that opens a socket gets nothing without one. CORS stays the gateway's.
        registry.addEndpoint("/ws").setAllowedOriginPatterns("*");
        registry.setErrorHandler(stompErrorHandler);
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic", "/queue");
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(stompAuthenticationInterceptor);
    }
}
