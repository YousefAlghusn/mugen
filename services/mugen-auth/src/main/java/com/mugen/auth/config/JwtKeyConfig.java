package com.mugen.auth.config;

import com.mugen.shared.auth.TokenType;
import com.mugen.web.security.PemKeys;
import com.mugen.web.security.TokenValidators;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.io.IOException;
import java.io.InputStream;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;

/**
 * Loads the RS256 keypair once at startup.
 * <p>
 * Asymmetric on purpose: under HS256 every service that verifies a token would also
 * hold the secret to mint one, so compromising a read-only service would let an
 * attacker forge tokens for anybody.
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
public class JwtKeyConfig {

    @Bean
    RSAPrivateKey jwtSigningKey(JwtProperties jwtProperties) throws IOException {
        try (InputStream pem = jwtProperties.privateKey().getInputStream()) {
            RSAPrivateKey key = RsaKeyConverters.pkcs8().convert(pem);
            log.info("Loaded RS256 signing key from {}", jwtProperties.privateKey().getDescription());
            return key;
        }
    }

    @Bean
    RSAPublicKey jwtVerificationKey(JwtProperties jwtProperties) {
        return PemKeys.publicKey(jwtProperties.publicKey());
    }

    /**
     * Signs both token types. {@code kid} is the key's RFC 7638 thumbprint, derived
     * from the key material rather than invented, so a rotation changes it
     * automatically and a verifier holding both keys can pick the right one.
     */
    @Bean
    JwtEncoder jwtEncoder(RSAPublicKey publicKey, RSAPrivateKey privateKey) throws Exception {
        RSAKey jwk = new RSAKey.Builder(publicKey)
                .privateKey(privateKey)
                .build();
        jwk = new RSAKey.Builder(jwk).keyID(jwk.computeThumbprint().toString()).build();

        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwk)));
    }

    /**
     * Verifies access tokens on this service's protected endpoints. {@code @Primary}
     * because the resource server resolves its decoder by type and there are two.
     */
    @Bean
    @Primary
    JwtDecoder accessTokenDecoder(RSAPublicKey publicKey, JwtProperties jwtProperties) {
        return decoderFor(publicKey, jwtProperties, TokenType.ACCESS);
    }

    /** Used only by the refresh endpoint; rejects access tokens. */
    @Bean
    JwtDecoder refreshTokenDecoder(RSAPublicKey publicKey, JwtProperties jwtProperties) {
        return decoderFor(publicKey, jwtProperties, TokenType.REFRESH);
    }

    private static JwtDecoder decoderFor(RSAPublicKey publicKey, JwtProperties jwtProperties, String tokenType) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(publicKey).build();
        decoder.setJwtValidator(TokenValidators.forType(jwtProperties.issuer(), tokenType));
        return decoder;
    }
}
