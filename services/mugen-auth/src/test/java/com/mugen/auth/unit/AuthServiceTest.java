package com.mugen.auth.unit;

import com.mugen.auth.config.JwtProperties;
import com.mugen.auth.dto.RequestContext;
import com.mugen.auth.entity.User;
import com.mugen.auth.exception.AuthExceptions;
import com.mugen.auth.repository.UserRepository;
import com.mugen.auth.service.AuthService;
import com.mugen.auth.service.JwtService;
import com.mugen.auth.service.SessionService;
import com.mugen.auth.service.UserEventPublisher;
import com.mugen.test.UnitTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * What a password login tells the caller. The rule is that nothing distinguishes
 * "no such account" from "wrong password" — and that a disabled account is only ever
 * reported to someone who has already proved they own it.
 */
@UnitTest
class AuthServiceTest {

    private static final String EMAIL = "kaneki@mugen.dev";
    private static final String PASSWORD = "correct horse battery";

    @Mock
    private UserRepository users;

    @Mock
    private SessionService sessionService;

    @Mock
    private JwtService jwtService;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtProperties jwtProperties;

    @Mock
    private UserEventPublisher userEventPublisher;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(users, sessionService, jwtService, passwordEncoder, jwtProperties,
                userEventPublisher);
    }

    @Test
    @DisplayName("an unknown email is refused as invalid credentials")
    void unknownEmail() {
        when(users.findByEmail(EMAIL)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.login(EMAIL, PASSWORD, RequestContext.unknown()))
                .isInstanceOf(AuthExceptions.InvalidCredentials.class);
    }

    @Test
    @DisplayName("a wrong password is refused exactly like an unknown email")
    void wrongPassword() {
        when(users.findByEmail(EMAIL)).thenReturn(Optional.of(User.withPassword("kaneki", EMAIL, "hash")));
        when(passwordEncoder.matches(PASSWORD, "hash")).thenReturn(false);

        assertThatThrownBy(() -> authService.login(EMAIL, PASSWORD, RequestContext.unknown()))
                .isInstanceOf(AuthExceptions.InvalidCredentials.class);
        verifyNoInteractions(sessionService);
    }

    @Test
    @DisplayName("an SSO-only account cannot be signed into with a password, and is never compared against null")
    void ssoOnlyAccount() {
        when(users.findByEmail(EMAIL)).thenReturn(Optional.of(User.fromSso("kaneki", EMAIL)));

        assertThatThrownBy(() -> authService.login(EMAIL, PASSWORD, RequestContext.unknown()))
                .isInstanceOf(AuthExceptions.InvalidCredentials.class);
        verify(passwordEncoder, never()).matches(any(), anyString());
    }

    @Test
    @DisplayName("a disabled account is reported as disabled once the password is proven")
    void disabledWithCorrectPassword() {
        when(users.findByEmail(EMAIL)).thenReturn(Optional.of(disabled()));
        when(passwordEncoder.matches(PASSWORD, "hash")).thenReturn(true);

        assertThatThrownBy(() -> authService.login(EMAIL, PASSWORD, RequestContext.unknown()))
                .isInstanceOf(AuthExceptions.AccountDisabled.class);
        verifyNoInteractions(sessionService);
    }

    @Test
    @DisplayName("a disabled account behind a wrong password is not disclosed as disabled")
    void disabledWithWrongPassword() {
        when(users.findByEmail(EMAIL)).thenReturn(Optional.of(disabled()));
        when(passwordEncoder.matches(PASSWORD, "hash")).thenReturn(false);

        assertThatThrownBy(() -> authService.login(EMAIL, PASSWORD, RequestContext.unknown()))
                .isInstanceOf(AuthExceptions.InvalidCredentials.class);
    }

    @Test
    @DisplayName("the email is looked up in the form it is stored in, whatever case the caller typed")
    void emailIsCanonicalised() {
        when(users.findByEmail(any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.login("  Kaneki@Mugen.DEV ", PASSWORD, RequestContext.unknown()))
                .isInstanceOf(AuthExceptions.InvalidCredentials.class);
        verify(users).findByEmail(EMAIL);
    }

    private static User disabled() {
        User user = User.withPassword("kaneki", EMAIL, "hash");
        user.disable();
        return user;
    }
}
