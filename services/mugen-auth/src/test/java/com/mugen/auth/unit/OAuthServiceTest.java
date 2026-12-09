package com.mugen.auth.unit;

import com.mugen.auth.config.SsoProperties;
import com.mugen.auth.dto.RequestContext;
import com.mugen.auth.dto.TokenPair;
import com.mugen.auth.entity.OAuthProvider;
import com.mugen.auth.entity.User;
import com.mugen.auth.exception.AuthExceptions;
import com.mugen.auth.oauth.AuthorizationRequestStore;
import com.mugen.auth.oauth.OAuthClientRegistry;
import com.mugen.auth.oauth.OAuthProfileMapper;
import com.mugen.auth.oauth.OAuthUserProfile;
import com.mugen.auth.oauth.PendingAuthorization;
import com.mugen.auth.service.AuthService;
import com.mugen.auth.service.OAuthService;
import com.mugen.auth.service.SsoAccountService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The SSO handshake's decisions, as opposed to its plumbing: whether a {@code state} is
 * spent by the browser and at the provider it was issued to. Which account the handshake
 * lands on is {@link SsoAccountServiceTest}'s.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OAuthServiceTest {

    private static final String CALLBACK = "http://localhost:8080/api/v1/auth/sso/google/callback";
    private static final String FRONTEND = "http://localhost:4200/auth/callback";

    @Mock
    private OAuthClientRegistry registry;

    @Mock
    private AuthorizationRequestStore pendingAuthorizations;

    @Mock
    private OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> tokenClient;

    @Mock
    private OAuth2UserService<OAuth2UserRequest, OAuth2User> userService;

    @Mock
    private SsoAccountService ssoAccountService;

    @Mock
    private AuthService authService;

    @Mock
    private OAuthProfileMapper profileMapper;

    private SsoProperties properties;
    private OAuthService oauthService;

    @BeforeEach
    void setUp() {
        properties = new SsoProperties(Duration.ofMinutes(5), FRONTEND, List.of(FRONTEND));
        oauthService = new OAuthService(
                registry, pendingAuthorizations, tokenClient, userService, ssoAccountService, authService, properties);

        when(registry.registrationFor(OAuthProvider.GOOGLE)).thenReturn(registration(CALLBACK));
        when(registry.mapperFor(OAuthProvider.GOOGLE)).thenReturn(profileMapper);
    }

    private static ClientRegistration registration(String redirectUri) {
        return ClientRegistration.withRegistrationId("google")
                .clientId("client-id")
                .clientSecret("client-secret")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri(redirectUri)
                .scope("openid", "email")
                .authorizationUri("https://accounts.google.com/o/oauth2/v2/auth")
                .tokenUri("https://oauth2.googleapis.com/token")
                .userInfoUri("https://www.googleapis.com/oauth2/v3/userinfo")
                .userNameAttributeName("sub")
                .build();
    }

    private static User userWithId(String username, String email) {
        User user = User.fromSso(username, email);
        ReflectionTestUtils.setField(user, "id", UUID.randomUUID());
        return user;
    }

    private static OAuthUserProfile verifiedProfile() {
        return new OAuthUserProfile("google-sub-1", "kaneki@mugen.dev", true, "kaneki");
    }

    // ---------------------------------------------------------------- begin ----

    @Nested
    @DisplayName("begin")
    class Begin {

        @Test
        @DisplayName("sends the browser to the provider with state and a PKCE challenge")
        void buildsAuthorizationUrl() {
            URI authorizationUri = oauthService.begin(OAuthProvider.GOOGLE, FRONTEND).authorizationUri();

            assertThat(authorizationUri.toString())
                    .startsWith("https://accounts.google.com/o/oauth2/v2/auth")
                    .contains("client_id=client-id")
                    .contains("state=")
                    .contains("code_challenge=")
                    // S256, never "plain" — a plain challenge is the verifier in
                    // clear text and protects against nothing.
                    .contains("code_challenge_method=S256");
        }

        @Test
        @DisplayName("keeps the code verifier server-side, never in the redirect")
        void storesVerifierOutOfBand() {
            OAuthService.SsoRedirect redirect = oauthService.begin(OAuthProvider.GOOGLE, null);

            ArgumentCaptor<PendingAuthorization> stored = ArgumentCaptor.forClass(PendingAuthorization.class);
            verify(pendingAuthorizations).save(any(), stored.capture());

            PendingAuthorization pending = stored.getValue();
            assertThat(pending.provider()).isEqualTo(OAuthProvider.GOOGLE);
            assertThat(pending.codeVerifier()).isNotBlank();
            assertThat(pending.redirectUri()).isEqualTo(FRONTEND);

            // The whole point of PKCE: the secret must not be observable to anyone
            // who can see the URL the browser was sent to.
            assertThat(redirect.authorizationUri().toString()).doesNotContain(pending.codeVerifier());
        }

        @Test
        @DisplayName("issues a browser nonce, and does not send it to the provider either")
        void issuesBrowserNonce() {
            OAuthService.SsoRedirect redirect = oauthService.begin(OAuthProvider.GOOGLE, FRONTEND);

            ArgumentCaptor<PendingAuthorization> stored = ArgumentCaptor.forClass(PendingAuthorization.class);
            verify(pendingAuthorizations).save(any(), stored.capture());

            assertThat(redirect.browserNonce()).isNotBlank();
            assertThat(stored.getValue().browserNonce()).isEqualTo(redirect.browserNonce());
            assertThat(redirect.authorizationUri().toString()).doesNotContain(redirect.browserNonce());
        }

        @Test
        @DisplayName("refuses a post-login target that is not on the allowlist")
        void rejectsUnlistedRedirect() {
            assertThatThrownBy(() -> oauthService.begin(OAuthProvider.GOOGLE, "https://evil.example/steal"))
                    .isInstanceOf(AuthExceptions.SsoRedirectNotAllowed.class);

            verify(pendingAuthorizations, never()).save(any(), any());
        }

        @Test
        @DisplayName("refuses to start when the configured redirect-uri is still a template")
        void rejectsTemplatedRedirectUri() {
            when(registry.registrationFor(OAuthProvider.GOOGLE))
                    .thenReturn(registration("{baseUrl}/login/oauth2/code/google"));

            assertThatThrownBy(() -> oauthService.begin(OAuthProvider.GOOGLE, FRONTEND))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("absolute URL");
        }
    }

    // --------------------------------------------------------- consumeState ----

    @Nested
    @DisplayName("consumeState")
    class ConsumeState {

        @Test
        @DisplayName("a state that was never issued is refused")
        void unknownStateRejected() {
            when(pendingAuthorizations.consume("nope")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> oauthService.consumeState("nope", "nonce"))
                    .isInstanceOf(AuthExceptions.SsoStateInvalid.class);
        }

        @Test
        @DisplayName("a missing state is refused without reaching Redis")
        void blankStateRejected() {
            assertThatThrownBy(() -> oauthService.consumeState("  ", "nonce"))
                    .isInstanceOf(AuthExceptions.SsoStateInvalid.class);

            verify(pendingAuthorizations, never()).consume(any());
        }

        @Test
        @DisplayName("a valid state from the wrong browser is refused — this is login CSRF")
        void mismatchedBrowserNonceRejected() {
            when(pendingAuthorizations.consume("state"))
                    .thenReturn(Optional.of(new PendingAuthorization(
                            OAuthProvider.GOOGLE, "verifier", FRONTEND, "issued-to-this-browser")));

            // The attacker holds a genuine code and state from their own sign-in and
            // has lured the victim's browser through the callback. The victim's
            // browser never received the nonce, so the flow stops here rather than
            // signing them into the attacker's account.
            assertThatThrownBy(() -> oauthService.consumeState("state", "some-other-browser"))
                    .isInstanceOf(AuthExceptions.SsoStateInvalid.class);
        }

        @Test
        @DisplayName("a callback with no SSO cookie at all is refused")
        void missingBrowserNonceRejected() {
            when(pendingAuthorizations.consume("state"))
                    .thenReturn(Optional.of(new PendingAuthorization(
                            OAuthProvider.GOOGLE, "verifier", FRONTEND, "issued-to-this-browser")));

            assertThatThrownBy(() -> oauthService.consumeState("state", null))
                    .isInstanceOf(AuthExceptions.SsoStateInvalid.class);
        }

        @Test
        @DisplayName("the browser that started the flow is let through")
        void matchingBrowserNonceAccepted() {
            PendingAuthorization issued =
                    new PendingAuthorization(OAuthProvider.GOOGLE, "verifier", FRONTEND, "nonce");
            when(pendingAuthorizations.consume("state")).thenReturn(Optional.of(issued));

            assertThat(oauthService.consumeState("state", "nonce")).isEqualTo(issued);
        }
    }

    // ------------------------------------------------------------- complete ----

    @Nested
    @DisplayName("complete")
    class Complete {

        private final PendingAuthorization pending =
                new PendingAuthorization(OAuthProvider.GOOGLE, "verifier", FRONTEND, "nonce");

        /**
         * A state is redeemable at the callback of the provider it was issued for, and
         * at no other — otherwise a code obtained through one provider's flow could be
         * redeemed against a registration it was never meant for.
         * <p>
         * Written over every pair rather than as one hardcoded mismatch, which is what
         * the version deleted with GitHub was: {@code OAuthProvider} has a single value
         * today, so the mismatch half covers nothing yet and the matching half is the
         * live assertion. The day a second provider is added the mismatch half starts
         * running by itself, which a test naming two providers could never do.
         */
        @Test
        @DisplayName("a state is redeemable only at the callback of the provider it was issued for")
        void stateIsBoundToTheProviderThatIssuedIt() {
            for (OAuthProvider issuedFor : OAuthProvider.values()) {
                for (OAuthProvider presentedAt : OAuthProvider.values()) {
                    PendingAuthorization issued =
                            new PendingAuthorization(issuedFor, "verifier", FRONTEND, "nonce");

                    if (issuedFor == presentedAt) {
                        // Reaches the exchange, which is as far as this test cares: the
                        // guard is the only thing between the two, and the exchange
                        // itself has its own tests.
                        when(tokenClient.getTokenResponse(any()))
                                .thenThrow(new IllegalStateException("reached the provider"));

                        assertThatThrownBy(() -> oauthService.complete(
                                presentedAt, issued, "code", "state", RequestContext.unknown()))
                                .isInstanceOf(AuthExceptions.SsoExchangeFailed.class);
                    } else {
                        assertThatThrownBy(() -> oauthService.complete(
                                presentedAt, issued, "code", "state", RequestContext.unknown()))
                                // SsoStateInvalid can only come from the guard: past it,
                                // a failure at the provider is SsoExchangeFailed.
                                .as("state issued for %s, presented at %s", issuedFor, presentedAt)
                                .isInstanceOf(AuthExceptions.SsoStateInvalid.class);
                    }
                }
            }
        }

        @Test
        @DisplayName("a callback with no code is refused")
        void rejectsMissingCode() {
            assertThatThrownBy(() -> oauthService.complete(
                    OAuthProvider.GOOGLE, pending, null, "state", RequestContext.unknown()))
                    .isInstanceOf(AuthExceptions.SsoStateInvalid.class);
        }

        @Test
        @DisplayName("a provider that rejects the exchange never reaches the database")
        void exchangeFailureIsContained() {
            when(tokenClient.getTokenResponse(any())).thenThrow(new IllegalStateException("invalid_grant"));

            assertThatThrownBy(() -> oauthService.complete(
                    OAuthProvider.GOOGLE, pending, "code", "state", RequestContext.unknown()))
                    .isInstanceOf(AuthExceptions.SsoExchangeFailed.class)
                    // The provider's own wording must not reach the client.
                    .hasMessageNotContaining("invalid_grant");

            verifyNoInteractions(ssoAccountService);
        }

        @Test
        @DisplayName("a completed handshake ends in the same token pair a password login would")
        void issuesTokensThroughAuthService() {
            User user = userWithId("kaneki", "kaneki@mugen.dev");
            TokenPair expected = new TokenPair("access", "refresh", Duration.ofMinutes(15));

            when(tokenClient.getTokenResponse(any())).thenReturn(accessTokenResponse());
            when(userService.loadUser(any())).thenReturn(googleUser());
            when(profileMapper.map(any(), any())).thenReturn(verifiedProfile());
            when(ssoAccountService.linkOrCreate(OAuthProvider.GOOGLE, verifiedProfile()))
                    .thenReturn(new SsoAccountService.SsoUser(user, false));
            when(authService.issueTokens(any(), any())).thenReturn(expected);

            RequestContext context = new RequestContext("JUnit", "127.0.0.1");
            TokenPair tokens = oauthService.complete(OAuthProvider.GOOGLE, pending, "code", "state", context);

            assertThat(tokens).isEqualTo(expected);
            verify(authService).issueTokens(user, context);
        }

        private OAuth2AccessTokenResponse accessTokenResponse() {
            return OAuth2AccessTokenResponse.withToken("provider-access-token")
                    .tokenType(OAuth2AccessToken.TokenType.BEARER)
                    .expiresIn(3600)
                    .build();
        }

        private OAuth2User googleUser() {
            return new DefaultOAuth2User(
                    List.of(),
                    Map.of("sub", "google-sub-1", "email", "kaneki@mugen.dev", "email_verified", true),
                    "sub");
        }
    }
}
