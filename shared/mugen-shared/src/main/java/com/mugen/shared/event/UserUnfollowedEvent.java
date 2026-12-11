package com.mugen.shared.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.UUID;

/**
 * Topic: mugen.user.unfollowed
 * Producer: mugen-user
 * Consumers: mugen-feed, mugen-notification
 * <p>
 * Keyed by the followee like {@link UserFollowedEvent}, so a follow and its unfollow land
 * on one partition and a read model never sees them out of order.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record UserUnfollowedEvent(
        UUID eventId,
        UUID followerId,
        UUID followeeId,
        Instant occurredAt
) implements DomainEvent {
}
