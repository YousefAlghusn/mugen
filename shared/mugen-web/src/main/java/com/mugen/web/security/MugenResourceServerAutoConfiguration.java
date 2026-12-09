package com.mugen.web.security;

import com.mugen.shared.auth.TokenType;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;

import java.security.interfaces.RSAPublicKey;
import java.util.Collection;

/**
 * Makes any servlet service a resource server over mugen-auth's tokens by setting
 * {@code mugen.jwt.public-key} and {@code mugen.jwt.issuer}: the key, the decoder with
 * the three checks, the authorities mapping, and {@link ResourceServerSecurity}.
 * <p>
 * Every bean is {@code @ConditionalOnMissingBean}, which is how mugen-auth keeps its
 * own two decoders (access and refresh) while taking the rest.
 */
@AutoConfiguration(after = MugenSecurityAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass({JwtDecoder.class, JwtAuthenticationConverter.class})
@ConditionalOnProperty("mugen.jwt.public-key")
@EnableConfigurationProperties(VerificationKeyProperties.class)
public class MugenResourceServerAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    RSAPublicKey jwtVerificationKey(VerificationKeyProperties verificationKeyProperties) {
        return PemKeys.publicKey(verificationKeyProperties.publicKey());
    }

    @Bean
    @ConditionalOnMissingBean
    JwtDecoder accessTokenDecoder(RSAPublicKey jwtVerificationKey, VerificationKeyProperties verificationKeyProperties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(jwtVerificationKey).build();
        decoder.setJwtValidator(TokenValidators.forType(verificationKeyProperties.issuer(), TokenType.ACCESS));
        return decoder;
    }

    /**
     * Maps the token's {@code roles} claim onto authorities. Spring's default reads
     * {@code scope} and prefixes {@code SCOPE_}, so without this every {@code hasRole}
     * check would silently fail against an otherwise valid token.
     */
    @Bean
    @ConditionalOnMissingBean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(MugenResourceServerAutoConfiguration::authoritiesFrom);
        return converter;
    }

    @Bean
    @ConditionalOnMissingBean
    ResourceServerSecurity resourceServerSecurity(JwtAuthenticationConverter jwtAuthenticationConverter,
                                                  PublicEndpointMatcher publicEndpointMatcher,
                                                  ProblemAuthenticationEntryPoint problemAuthenticationEntryPoint,
                                                  ProblemAccessDeniedHandler problemAccessDeniedHandler) {
        return new ResourceServerSecurity(
                jwtAuthenticationConverter, publicEndpointMatcher, problemAuthenticationEntryPoint, problemAccessDeniedHandler);
    }

    private static Collection<GrantedAuthority> authoritiesFrom(Jwt jwt) {
        return CurrentUser.roles(jwt).stream()
                .map(role -> (GrantedAuthority) new SimpleGrantedAuthority(role))
                .toList();
    }
}
