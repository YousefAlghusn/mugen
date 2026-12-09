package com.mugen.auth.unit;

import com.mugen.auth.entity.OAuthLink;
import com.mugen.auth.entity.OAuthProvider;
import com.mugen.auth.entity.User;
import com.mugen.auth.exception.AuthExceptions;
import com.mugen.auth.oauth.OAuthUserProfile;
import com.mugen.auth.repository.OAuthLinkRepository;
import com.mugen.auth.repository.UserRepository;
import com.mugen.auth.service.SsoAccountService;
import com.mugen.auth.service.UserEventPublisher;
import com.mugen.test.UnitTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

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
 * Which mugen account a provider identity lands on. One decision here hands a stranger
 * someone else's account if it ever changes: whether an unverified provider email may
 * be matched onto an existing account.
 */
@UnitTest
@MockitoSettings(strictness = Strictness.LENIENT)
class SsoAccountServiceTest {

    @Mock
    private UserRepository users;

    @Mock
    private OAuthLinkRepository links;

    @Mock
    private UserEventPublisher userEvents;

    private SsoAccountService ssoAccountService;

    @BeforeEach
    void setUp() {
        ssoAccountService = new SsoAccountService(users, links, userEvents);
    }

    private static User userWithId(String username, String email) {
        User user = User.fromSso(username, email);
        ReflectionTestUtils.setField(user, "id", UUID.randomUUID());
        return user;
    }

    private static OAuthUserProfile verifiedProfile() {
        return new OAuthUserProfile("google-sub-1", "kaneki@mugen.dev", true, "kaneki");
    }

    @Nested
    @DisplayName("linkOrCreate")
    class LinkOrCreate {

        @Test
        @DisplayName("an existing link wins outright, without consulting the email at all")
        void existingLinkShortCircuits() {
            User user = userWithId("kaneki", "kaneki@mugen.dev");
            when(links.findByProviderAccount(OAuthProvider.GOOGLE, "google-sub-1"))
                    .thenReturn(Optional.of(OAuthLink.link(user, OAuthProvider.GOOGLE, "google-sub-1")));

            // Deliberately unverified: once a link exists it is the identity, so the
            // person changing their Google email must not break their sign-in.
            OAuthUserProfile changedEmail =
                    new OAuthUserProfile("google-sub-1", "new-address@mugen.dev", false, "kaneki");

            SsoAccountService.SsoUser resolved = ssoAccountService.linkOrCreate(OAuthProvider.GOOGLE, changedEmail);

            assertThat(resolved.user()).isSameAs(user);
            assertThat(resolved.created()).isFalse();
            verify(users, never()).findByEmail(any());
        }

        @Test
        @DisplayName("a disabled account cannot be signed into through SSO")
        void disabledAccountRefused() {
            User user = userWithId("kaneki", "kaneki@mugen.dev");
            user.disable();
            when(links.findByProviderAccount(OAuthProvider.GOOGLE, "google-sub-1"))
                    .thenReturn(Optional.of(OAuthLink.link(user, OAuthProvider.GOOGLE, "google-sub-1")));

            assertThatThrownBy(() -> ssoAccountService.linkOrCreate(OAuthProvider.GOOGLE, verifiedProfile()))
                    .isInstanceOf(AuthExceptions.AccountDisabled.class);
        }

        @Test
        @DisplayName("an unverified email is never matched onto an existing account")
        void unverifiedEmailIsRefused() {
            when(links.findByProviderAccount(any(), any())).thenReturn(Optional.empty());
            OAuthUserProfile unverified =
                    new OAuthUserProfile("google-sub-1", "kaneki@mugen.dev", false, "kaneki");

            assertThatThrownBy(() -> ssoAccountService.linkOrCreate(OAuthProvider.GOOGLE, unverified))
                    .isInstanceOf(AuthExceptions.SsoEmailNotVerified.class);

            // The account-takeover path this closes: an attacker puts a victim's
            // address on a throwaway provider account. Nothing may be read or
            // written on the strength of an unverified claim.
            verify(users, never()).findByEmail(any());
            verify(users, never()).saveAndFlush(any());
            verify(links, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("a provider that shares no email cannot create an account")
        void missingEmailIsRefused() {
            when(links.findByProviderAccount(any(), any())).thenReturn(Optional.empty());
            OAuthUserProfile noEmail = new OAuthUserProfile("sub-1", null, false, "kaneki");

            assertThatThrownBy(() -> ssoAccountService.linkOrCreate(OAuthProvider.GOOGLE, noEmail))
                    .isInstanceOf(AuthExceptions.SsoEmailUnavailable.class);
        }

        @Test
        @DisplayName("a verified email links to the account that already owns it")
        void verifiedEmailLinksToExistingAccount() {
            User existing = userWithId("kaneki", "kaneki@mugen.dev");
            when(links.findByProviderAccount(any(), any())).thenReturn(Optional.empty());
            when(users.findByEmail("kaneki@mugen.dev")).thenReturn(Optional.of(existing));
            when(links.existsByUserIdAndProvider(existing.getId(), OAuthProvider.GOOGLE)).thenReturn(false);

            SsoAccountService.SsoUser resolved = ssoAccountService.linkOrCreate(OAuthProvider.GOOGLE, verifiedProfile());

            assertThat(resolved.user()).isSameAs(existing);
            assertThat(resolved.created()).isFalse();
            verify(users, never()).saveAndFlush(any());

            ArgumentCaptor<OAuthLink> saved = ArgumentCaptor.forClass(OAuthLink.class);
            verify(links).saveAndFlush(saved.capture());
            assertThat(saved.getValue().getProviderUserId()).isEqualTo("google-sub-1");
        }

        @Test
        @DisplayName("a first-time sign-in creates a password-less account")
        void firstSignInCreatesAccount() {
            when(links.findByProviderAccount(any(), any())).thenReturn(Optional.empty());
            when(users.findByEmail("kaneki@mugen.dev")).thenReturn(Optional.empty());
            when(users.existsByUsername("kaneki")).thenReturn(false);
            when(users.saveAndFlush(any())).thenAnswer(invocation -> {
                User created = invocation.getArgument(0);
                ReflectionTestUtils.setField(created, "id", UUID.randomUUID());
                return created;
            });

            SsoAccountService.SsoUser resolved = ssoAccountService.linkOrCreate(OAuthProvider.GOOGLE, verifiedProfile());

            assertThat(resolved.created()).isTrue();
            assertThat(resolved.user().getUsername()).isEqualTo("kaneki");
            assertThat(resolved.user().getEmail()).isEqualTo("kaneki@mugen.dev");
            // No hash to compare against means no password login on this account —
            // AuthService.login refuses it rather than comparing against null.
            assertThat(resolved.user().hasPassword()).isFalse();
        }

        @Test
        @DisplayName("a taken username is not a reason to fail the sign-in")
        void usernameCollisionIsResolved() {
            when(links.findByProviderAccount(any(), any())).thenReturn(Optional.empty());
            when(users.findByEmail("kaneki@mugen.dev")).thenReturn(Optional.empty());
            when(users.existsByUsername("kaneki")).thenReturn(true);
            when(users.saveAndFlush(any())).thenAnswer(invocation -> {
                User created = invocation.getArgument(0);
                ReflectionTestUtils.setField(created, "id", UUID.randomUUID());
                return created;
            });

            SsoAccountService.SsoUser resolved = ssoAccountService.linkOrCreate(OAuthProvider.GOOGLE, verifiedProfile());

            assertThat(resolved.user().getUsername())
                    .isNotEqualTo("kaneki")
                    .startsWith("kaneki")
                    .hasSizeLessThanOrEqualTo(50);
        }

        @Test
        @DisplayName("a second provider account cannot be linked onto the same user")
        void secondAccountForSameProviderRejected() {
            User existing = userWithId("kaneki", "kaneki@mugen.dev");
            when(links.findByProviderAccount(any(), any())).thenReturn(Optional.empty());
            when(users.findByEmail("kaneki@mugen.dev")).thenReturn(Optional.of(existing));
            when(links.existsByUserIdAndProvider(existing.getId(), OAuthProvider.GOOGLE)).thenReturn(true);

            assertThatThrownBy(() -> ssoAccountService.linkOrCreate(OAuthProvider.GOOGLE, verifiedProfile()))
                    .isInstanceOf(AuthExceptions.SsoProviderAlreadyLinked.class);
        }

        /**
         * The recovery this used to attempt could not have worked: after a failed flush
         * Hibernate replays the same insert before the next statement, so the re-read
         * threw the violation again. Proven against a real database — see
         * docs/dev/context.md, "The recovery that could not run".
         */
        @Test
        @DisplayName("losing the race to create a link rolls the whole sign-in back")
        void concurrentFirstSignInIsRefusedAndRolledBack() {
            when(links.findByProviderAccount(OAuthProvider.GOOGLE, "google-sub-1"))
                    .thenReturn(Optional.empty());
            when(users.findByEmail("kaneki@mugen.dev")).thenReturn(Optional.empty());
            when(users.existsByUsername(any())).thenReturn(false);
            when(users.saveAndFlush(any())).thenAnswer(invocation -> {
                User created = invocation.getArgument(0);
                ReflectionTestUtils.setField(created, "id", UUID.randomUUID());
                return created;
            });
            when(links.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("uq_oauth_links"));

            assertThatThrownBy(() -> ssoAccountService.linkOrCreate(OAuthProvider.GOOGLE, verifiedProfile()))
                    .isInstanceOf(AuthExceptions.SsoSignInConflict.class);

            // No event for an account that is about to be rolled back: a profile in
            // mugen-user for a user row that will not exist is worse than none.
            verifyNoInteractions(userEvents);
        }
    }

    /**
     * SSO creates accounts just as registration does, so it owes the same
     * {@code mugen.user.registered} event — and owes it exactly once. An account
     * that never emits it has no profile in mugen-user, permanently; one that emits
     * it twice would be fine (consumers deduplicate on eventId) but for the account
     * that does not exist, which is the case the race below covers.
     */
    @Nested
    @DisplayName("linkOrCreate → mugen.user.registered")
    class RegistrationEvent {

        @Test
        @DisplayName("a first-time sign-in announces the new account")
        void firstSignInPublishes() {
            when(links.findByProviderAccount(any(), any())).thenReturn(Optional.empty());
            when(users.findByEmail("kaneki@mugen.dev")).thenReturn(Optional.empty());
            when(users.existsByUsername(any())).thenReturn(false);
            when(users.saveAndFlush(any())).thenAnswer(invocation -> {
                User created = invocation.getArgument(0);
                ReflectionTestUtils.setField(created, "id", UUID.randomUUID());
                return created;
            });

            SsoAccountService.SsoUser resolved = ssoAccountService.linkOrCreate(OAuthProvider.GOOGLE, verifiedProfile());

            verify(userEvents).userRegistered(resolved.user());
        }

        @Test
        @DisplayName("signing in again through an existing link announces nothing")
        void returningUserPublishesNothing() {
            User existing = userWithId("kaneki", "kaneki@mugen.dev");
            when(links.findByProviderAccount(any(), any()))
                    .thenReturn(Optional.of(OAuthLink.link(existing, OAuthProvider.GOOGLE, "google-sub-1")));

            ssoAccountService.linkOrCreate(OAuthProvider.GOOGLE, verifiedProfile());

            verifyNoInteractions(userEvents);
        }

        @Test
        @DisplayName("linking a provider to an account that already exists announces nothing")
        void linkingExistingAccountPublishesNothing() {
            User existing = userWithId("kaneki", "kaneki@mugen.dev");
            when(links.findByProviderAccount(any(), any())).thenReturn(Optional.empty());
            when(users.findByEmail("kaneki@mugen.dev")).thenReturn(Optional.of(existing));
            when(links.existsByUserIdAndProvider(existing.getId(), OAuthProvider.GOOGLE)).thenReturn(false);

            ssoAccountService.linkOrCreate(OAuthProvider.GOOGLE, verifiedProfile());

            // The account is not new. mugen-user already has its profile, and a
            // second event would be an update it has no way to interpret.
            verifyNoInteractions(userEvents);
        }
    }
}
