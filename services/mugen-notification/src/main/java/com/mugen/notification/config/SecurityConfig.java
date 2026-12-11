package com.mugen.notification.config;

import com.mugen.web.security.ResourceServerSecurity;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;

/** The standard mugen chain, with the WebSocket upgrade left to the STOMP CONNECT check. */
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, ResourceServerSecurity resourceServerSecurity) throws Exception {
        // Before the standard rules, whose last is anyRequest(). A browser cannot put a
        // header on the upgrade, so the token comes on CONNECT: StompAuthenticationInterceptor.
        http.authorizeHttpRequests(auth -> auth.requestMatchers(HttpMethod.GET, "/ws").permitAll());
        return resourceServerSecurity.configure(http).build();
    }
}
