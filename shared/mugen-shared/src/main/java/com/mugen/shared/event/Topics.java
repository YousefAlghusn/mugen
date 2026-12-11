package com.mugen.shared.event;

/**
 * Every Kafka topic in the system, beside the event records they carry. The producer and
 * each consumer name a topic through here, so a rename cannot leave one side listening
 * to a topic nobody writes. {@code config/kafka/init-topics.sh} creates them.
 */
public final class Topics {

    /** {@link UserRegisteredEvent}. Producer: auth. Consumers: user, search. */
    public static final String USER_REGISTERED = "mugen.user.registered";

    /** {@link UserProfileUpdatedEvent}. Producer: user. Consumers: feed, notification, search. */
    public static final String USER_PROFILE_UPDATED = "mugen.user.profile-updated";

    /** {@link UserFollowedEvent}. Producer: user. Consumers: feed, notification. */
    public static final String USER_FOLLOWED = "mugen.user.followed";

    /** {@link UserUnfollowedEvent}. Producer: user. Consumers: feed, notification. */
    public static final String USER_UNFOLLOWED = "mugen.user.unfollowed";

    /** {@link PostCreatedEvent}. Producer: post. Consumers: feed, search, notification. */
    public static final String POST_CREATED = "mugen.post.created";

    /** {@link PostLikedEvent}. Producer: post. Consumers: notification, feed. */
    public static final String POST_LIKED = "mugen.post.liked";

    /** {@link VideoTranscodeJobEvent}. Producer: video. Consumer: transcode. */
    public static final String VIDEO_TRANSCODE_JOBS = "mugen.video.transcode.jobs";

    /** {@link VideoProgressEvent}. Producer: transcode. Consumers: video, notification. */
    public static final String VIDEO_PROGRESS_EVENTS = "mugen.video.progress.events";

    /** {@link PaymentCompletedEvent}. Producer: payment. Consumers: notification. */
    public static final String PAYMENT_COMPLETED = "mugen.payment.completed";

    private Topics() {
    }
}
