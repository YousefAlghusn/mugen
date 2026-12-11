package com.mugen.shared.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.UUID;

/**
 * A profile's public face changed, so services keeping a copy of it can update theirs.
 *
 * @param avatarKey object key in {@code mugen-avatars}, or null when the profile has none
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record UserProfileUpdatedEvent(
        UUID eventId,
        UUID userId,
        String displayName,
        String avatarKey,
        Instant occurredAt
) implements DomainEvent {
}
