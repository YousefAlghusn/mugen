package com.mugen.gateway.config;

import com.mugen.shared.auth.TokenType;
import com.mugen.web.security.PemKeys;
import com.mugen.web.security.TokenValidators;
import com.mugen.web.security.VerificationKeyProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;

import java.security.interfaces.RSAPublicKey;

/** Loads mugen-auth's public key once at startup and builds the decoder every request goes through. */
@Configuration(proxyBeanMethods = false)
// Bound here because mugen-web's resource-server auto-configuration, which normally
// does it, is servlet-only; the record itself is stack-neutral.
@EnableConfigurationProperties(VerificationKeyProperties.class)
public class PublicKeyConfig {

    @Bean
    RSAPublicKey jwtVerificationKey(VerificationKeyProperties verificationKeyProperties) {
        return PemKeys.publicKey(verificationKeyProperties.publicKey());
    }

    @Bean
    ReactiveJwtDecoder accessTokenDecoder(RSAPublicKey jwtVerificationKey, VerificationKeyProperties verificationKeyProperties) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withPublicKey(jwtVerificationKey).build();
        decoder.setJwtValidator(TokenValidators.forType(verificationKeyProperties.issuer(), TokenType.ACCESS));
        return decoder;
    }
}
