package com.mugen.auth.service;

import com.mugen.auth.entity.OAuthLink;
import com.mugen.auth.entity.OAuthProvider;
import com.mugen.auth.entity.User;
import com.mugen.auth.exception.AuthExceptions;
import com.mugen.auth.oauth.OAuthUserProfile;
import com.mugen.auth.oauth.UsernameSuggestions;
import com.mugen.auth.repository.OAuthLinkRepository;
import com.mugen.auth.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/** Resolves a provider identity to a mugen account, creating one on a first sign-in. */
@Slf4j
@Service
@RequiredArgsConstructor
public class SsoAccountService {

    /** Bounded so a pathologically popular handle cannot spin here. */
    private static final int USERNAME_ATTEMPTS = 5;

    private final UserRepository users;
    private final OAuthLinkRepository oauthLinks;
    private final UserEventPublisher userEventPublisher;

    /**
     * The order of the checks is the security-relevant part: an existing link wins
     * outright (keyed on the provider's immutable account id, so it survives an email
     * change); otherwise a <em>verified</em> email is required, because an unverified
     * one is only a claim and would let anyone squat a stranger's account; and a
     * verified address matching an existing account links to it, on the same proof a
     * password reset relies on.
     * <p>
     * One transaction for the user row, the link row and the outbox event — a separate
     * bean from {@link OAuthService} so the call reaches it through the proxy.
     */
    @Transactional
    public SsoUser linkOrCreate(OAuthProvider provider, OAuthUserProfile profile) {
        Optional<OAuthLink> existingLink = oauthLinks.findByProviderAccount(provider, profile.providerUserId());
        if (existingLink.isPresent()) {
            User linked = existingLink.get().getUser();
            requireEnabled(linked);
            return new SsoUser(linked, false);
        }

        if (!profile.hasEmail()) {
            throw new AuthExceptions.SsoEmailUnavailable(provider.name());
        }
        if (!profile.emailVerified()) {
            // WARN, not INFO: this is a refused account takeover attempt as often
            // as it is a misconfigured provider account.
            log.warn("Refused SSO for an unverified email address provider={}", provider);
            throw new AuthExceptions.SsoEmailNotVerified(provider.name());
        }

        String email = User.canonicalEmail(profile.email());
        Optional<User> byEmail = users.findByEmail(email);

        User user;
        boolean created;
        if (byEmail.isPresent()) {
            user = byEmail.get();
            requireEnabled(user);

            // uq_oauth_links_user_provider allows one link per provider per user.
            // Reached when someone signs in with a second Google account whose
            // verified email is already on a mugen account linked to a first one.
            if (oauthLinks.existsByUserIdAndProvider(user.getId(), provider)) {
                throw new AuthExceptions.SsoProviderAlreadyLinked(provider.name());
            }
            created = false;
        } else {
            user = users.saveAndFlush(User.fromSso(availableUsername(profile.suggestedUsername()), email));
            created = true;
        }

        try {
            oauthLinks.saveAndFlush(OAuthLink.link(user, provider, profile.providerUserId()));
        } catch (DataIntegrityViolationException ex) {
            // Two first-time sign-ins for one provider account, refused by
            // uq_oauth_links_provider_account. After a failed flush Hibernate cannot even
            // read, so nothing is recoverable here — and rolling back is the better answer
            // anyway: it takes the account this call just created with it. See context.md,
            // "The recovery that could not run".
            log.warn("Concurrent first sign-in for one provider account, rolling back provider={}", provider);
            throw new AuthExceptions.SsoSignInConflict(provider.name());
        }

        // A first SSO sign-in creates an account exactly as registration does, so it
        // owes the same event — same transaction, same reasoning.
        if (created) {
            userEventPublisher.userRegistered(user);
        }

        return new SsoUser(user, created);
    }

    /**
     * Finds a free username near the provider's suggestion.
     * <p>
     * Suffixes are random, not sequential: {@code kaneki2} would tell the next person
     * how many accounts already share that handle. The unique index is the guarantee;
     * a lost race surfaces as the violation {@link #linkOrCreate} already handles.
     */
    private String availableUsername(String suggestion) {
        if (!users.existsByUsername(suggestion)) {
            return suggestion;
        }

        for (int attempt = 0; attempt < USERNAME_ATTEMPTS; attempt++) {
            String candidate = UsernameSuggestions.withSuffix(
                    suggestion, ThreadLocalRandom.current().nextInt(1_000, 10_000));
            if (!users.existsByUsername(candidate)) {
                return candidate;
            }
        }

        // Wide enough that a collision here is not worth another round trip.
        return UsernameSuggestions.withSuffix(suggestion, ThreadLocalRandom.current().nextInt(100_000, 1_000_000));
    }

    private static void requireEnabled(User user) {
        if (!user.isEnabled()) {
            throw new AuthExceptions.AccountDisabled();
        }
    }

    /**
     * @param created whether this sign-in brought a new account into existence — the
     *                reason this is not just a {@link User}
     */
    public record SsoUser(User user, boolean created) {
    }
}
