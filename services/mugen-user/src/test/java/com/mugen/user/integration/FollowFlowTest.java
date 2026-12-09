package com.mugen.user.integration;

import com.mugen.outbox.OutboxEvent;
import com.mugen.outbox.OutboxEventRepository;
import com.mugen.shared.error.ErrorCode;
import com.mugen.shared.event.Topics;
import com.mugen.test.IntegrationTest;
import com.mugen.test.Responses;
import com.mugen.user.support.Profiles;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A follow is a row, two counters and an event, all or nothing; and the lists behind
 * it page by keyset. Everything here needs the real database: the duplicate is decided
 * by the primary key, the counters by SQL, the pages by an index range.
 */
@IntegrationTest
class FollowFlowTest {

    @Autowired private MockMvc mvc;
    @Autowired private Profiles profiles;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void followingSomeoneCountsOnBothSidesAndQueuesTheEvent() throws Exception {
        Profiles.Person follower = profiles.registered();
        Profiles.Person followee = profiles.registered();

        mvc.perform(post("/api/v1/users/{id}/follow", followee.userId()).header(HttpHeaders.AUTHORIZATION, follower.bearer()))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/v2/users/{id}", followee.userId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.followerCount").value(1))
                .andExpect(jsonPath("$.followingCount").value(0));
        mvc.perform(get("/api/v2/users/{id}", follower.userId()))
                .andExpect(jsonPath("$.followerCount").value(0))
                .andExpect(jsonPath("$.followingCount").value(1));

        assertThat(followEventsFor(follower, followee)).hasSize(1);
    }

    @Test
    void followingTwiceIsAConflictAndCountsOnce() throws Exception {
        Profiles.Person follower = profiles.registered();
        Profiles.Person followee = profiles.registered();
        follow(follower, followee);

        mvc.perform(post("/api/v1/users/{id}/follow", followee.userId()).header(HttpHeaders.AUTHORIZATION, follower.bearer()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(ErrorCode.ALREADY_FOLLOWING.name()));

        mvc.perform(get("/api/v2/users/{id}", followee.userId()))
                .andExpect(jsonPath("$.followerCount").value(1));
        mvc.perform(get("/api/v2/users/{id}", follower.userId()))
                .andExpect(jsonPath("$.followingCount").value(1));
        assertThat(followEventsFor(follower, followee)).hasSize(1);
    }

    /** A follow of somebody with no profile is a 404, not a foreign-key failure reported as a 409. */
    @Test
    void followingSomebodyWhoDoesNotExistIsNotFound() throws Exception {
        Profiles.Person follower = profiles.registered();

        mvc.perform(post("/api/v1/users/{id}/follow", UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, follower.bearer()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(ErrorCode.USER_NOT_FOUND.name()));
    }

    /**
     * Racing follows of one pair create one follow: the primary key decides, not a read,
     * so every loser is the 409 and the counters move once.
     */
    @Test
    void concurrentFollowsCountOnce() throws Exception {
        Profiles.Person follower = profiles.registered();
        Profiles.Person followee = profiles.registered();

        List<Integer> answered = race(8, () -> mvc.perform(post("/api/v1/users/{id}/follow", followee.userId())
                        .header(HttpHeaders.AUTHORIZATION, follower.bearer()))
                .andReturn().getResponse().getStatus());

        assertThat(answered).filteredOn(code -> code == 204).hasSize(1);
        assertThat(answered).filteredOn(code -> code != 204).containsOnly(409);
        mvc.perform(get("/api/v2/users/{id}", followee.userId()))
                .andExpect(jsonPath("$.followerCount").value(1));
        assertThat(followEventsFor(follower, followee)).hasSize(1);
    }

    @Test
    void followingYourselfIsRefused() throws Exception {
        Profiles.Person person = profiles.registered();

        mvc.perform(post("/api/v1/users/{id}/follow", person.userId()).header(HttpHeaders.AUTHORIZATION, person.bearer()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value(ErrorCode.BUSINESS_RULE_VIOLATION.name()));
    }

    /** A valid token for an account whose profile has not arrived is a 404, not a foreign-key 409. */
    @Test
    void aCallerWithoutAProfileYetGetsNotFoundNotConflict() throws Exception {
        Profiles.Person early = profiles.unregistered();
        Profiles.Person followee = profiles.registered();

        mvc.perform(post("/api/v1/users/{id}/follow", followee.userId()).header(HttpHeaders.AUTHORIZATION, early.bearer()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(ErrorCode.USER_NOT_FOUND.name()));
    }

    @Test
    void unfollowingReversesTheCountsAndASecondTimeIsNotFound() throws Exception {
        Profiles.Person follower = profiles.registered();
        Profiles.Person followee = profiles.registered();
        follow(follower, followee);

        mvc.perform(delete("/api/v1/users/{id}/follow", followee.userId()).header(HttpHeaders.AUTHORIZATION, follower.bearer()))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/users/{id}/follow", followee.userId()).header(HttpHeaders.AUTHORIZATION, follower.bearer()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(ErrorCode.FOLLOW_NOT_FOUND.name()));

        mvc.perform(get("/api/v2/users/{id}", followee.userId()))
                .andExpect(jsonPath("$.followerCount").value(0));
    }

    /**
     * Racing unfollows of one pair remove one follow and decrement once. Deciding on a
     * read first let every racer pass the check, so the counters went negative.
     */
    @Test
    void concurrentUnfollowsDecrementOnce() throws Exception {
        Profiles.Person follower = profiles.registered();
        Profiles.Person followee = profiles.registered();
        follow(follower, followee);

        List<Integer> answered = race(8, () -> mvc.perform(delete("/api/v1/users/{id}/follow", followee.userId())
                        .header(HttpHeaders.AUTHORIZATION, follower.bearer()))
                .andReturn().getResponse().getStatus());

        assertThat(answered).filteredOn(code -> code == 204).hasSize(1);
        assertThat(answered).filteredOn(code -> code != 204).containsOnly(404);

        mvc.perform(get("/api/v2/users/{id}", followee.userId()))
                .andExpect(jsonPath("$.followerCount").value(0));
        mvc.perform(get("/api/v2/users/{id}", follower.userId()))
                .andExpect(jsonPath("$.followingCount").value(0));
    }

    /**
     * The invariant a keyset cursor exists for: walking every page yields each follower
     * exactly once, newest first, however the pages are cut.
     */
    @Test
    void followersPageWithoutGapsOrRepeats() throws Exception {
        Profiles.Person popular = profiles.registered();
        List<String> fans = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            Profiles.Person fan = profiles.registered();
            follow(fan, popular);
            fans.add(fan.userId().toString());
        }

        List<String> seen = walk("/api/v1/users/{id}/followers", popular, 2);

        assertThat(seen).containsExactlyElementsOf(fans.reversed());
    }

    /** The other list runs on a different query and key; the same walk must hold for it. */
    @Test
    void followingPagesWithoutGapsOrRepeats() throws Exception {
        Profiles.Person fan = profiles.registered();
        List<String> idols = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            Profiles.Person idol = profiles.registered();
            follow(fan, idol);
            idols.add(idol.userId().toString());
        }

        List<String> seen = walk("/api/v1/users/{id}/following", fan, 2);

        assertThat(seen).containsExactlyElementsOf(idols.reversed());
    }

    /**
     * Follows in the same instant are ordered by id, so a page boundary between two of
     * them loses or repeats nothing. Back-to-back requests almost never share a
     * microsecond, so the test makes them.
     */
    @Test
    void followsInTheSameInstantPageWithoutGapsOrRepeats() throws Exception {
        Profiles.Person popular = profiles.registered();
        List<String> fans = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            Profiles.Person fan = profiles.registered();
            follow(fan, popular);
            fans.add(fan.userId().toString());
        }
        jdbc.update("UPDATE follows SET created_at = ? WHERE followee_id = ?",
                Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")), popular.userId());

        List<String> seen = walk("/api/v1/users/{id}/followers", popular, 1);

        assertThat(seen).containsExactlyInAnyOrderElementsOf(fans);
    }

    /** Valid base64 of "not-a-cursor": well-formed on the wire, but no instant and id inside. */
    @Test
    void aCursorNobodyIssuedIsRefused() throws Exception {
        Profiles.Person person = profiles.registered();

        mvc.perform(get("/api/v1/users/{id}/followers", person.userId()).param("cursor", "bm90LWEtY3Vyc29y"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value(ErrorCode.BUSINESS_RULE_VIOLATION.name()));
    }

    @Test
    void followingListShowsWhoTheyFollow() throws Exception {
        Profiles.Person follower = profiles.registered();
        Profiles.Person followee = profiles.registered();
        follow(follower, followee);

        mvc.perform(get("/api/v1/users/{id}/following", follower.userId()).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].userId").value(followee.userId().toString()))
                .andExpect(jsonPath("$.items[0].username").value(followee.username()))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
    }

    private void follow(Profiles.Person follower, Profiles.Person followee) throws Exception {
        mvc.perform(post("/api/v1/users/{id}/follow", followee.userId()).header(HttpHeaders.AUTHORIZATION, follower.bearer()))
                .andExpect(status().isNoContent());
    }

    /** This pair's events only: other tests' rows share the table. */
    private List<OutboxEvent> followEventsFor(Profiles.Person follower, Profiles.Person followee) {
        return outbox.findAll().stream()
                .filter(event -> event.getTopic().equals(Topics.USER_FOLLOWED))
                .filter(event -> event.getMessageKey().equals(followee.userId().toString()))
                .filter(event -> event.getPayloadJson().contains(follower.userId().toString()))
                .toList();
    }

    /** Every user id on every page, following nextCursor; bounded so a cursor that loops fails instead of hanging. */
    private List<String> walk(String listPath, Profiles.Person owner, int limit) throws Exception {
        List<String> seen = new ArrayList<>();
        String cursor = "";
        for (int page = 0; page < 20 && cursor != null; page++) {
            MvcResult result = mvc.perform(get(listPath, owner.userId()).param("limit", String.valueOf(limit)).param("cursor", cursor))
                    .andExpect(status().isOk())
                    .andReturn();
            seen.addAll(Responses.<List<String>>at(result, "$.items[*].userId"));
            cursor = Responses.at(result, "$.nextCursor");
        }
        assertThat(cursor).as("still paging after 20 pages: the cursor does not advance").isNull();
        return seen;
    }

    /** {@code racers} copies of one request released together; their statuses, in no order. */
    private static List<Integer> race(int racers, Callable<Integer> request) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> statuses = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(racers)) {
            for (int i = 0; i < racers; i++) {
                statuses.add(pool.submit(() -> {
                    start.await();
                    return request.call();
                }));
            }
            start.countDown();
        }
        List<Integer> answered = new ArrayList<>();
        for (Future<Integer> status : statuses) {
            answered.add(status.get(30, TimeUnit.SECONDS));
        }
        return answered;
    }
}
