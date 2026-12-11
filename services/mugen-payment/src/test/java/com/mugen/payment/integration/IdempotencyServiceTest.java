package com.mugen.payment.integration;

import com.mugen.payment.exception.PaymentExceptions;
import com.mugen.payment.service.IdempotencyService;
import com.mugen.test.IntegrationTest;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Against a real Redis, because SET NX is what decides between racing requests and the
 * expiry is what keeps a key from being held for ever.
 */
@IntegrationTest
class IdempotencyServiceTest {

    private static final String FINGERPRINT = "12.5 EUR";

    @Autowired private IdempotencyService idempotency;
    @Autowired private StringRedisTemplate redis;

    record Answer(UUID paymentId, String status) {
    }

    @Nested
    class AFreshKey {

        @Test
        void isClaimedByItsFirstRequest() {
            assertThat(idempotency.claim(UUID.randomUUID(), key(), FINGERPRINT, Answer.class)).isEmpty();
        }

        /** The key is the caller's own: the same string from someone else is a different key. */
        @Test
        void isClaimedPerCaller() {
            UUID alice = UUID.randomUUID();
            UUID bob = UUID.randomUUID();
            String key = key();
            idempotency.claim(alice, key, FINGERPRINT, Answer.class);

            assertThat(idempotency.claim(bob, key, FINGERPRINT, Answer.class)).isEmpty();
        }

        /** A request that dies mid-flight must not hold its key for ever. */
        @Test
        void isHeldForALimitedTime() {
            UUID userId = UUID.randomUUID();
            String key = key();

            idempotency.claim(userId, key, FINGERPRINT, Answer.class);

            assertThat(secondsToLive(userId, key)).isPositive();
        }
    }

    @Nested
    class WhileTheFirstRequestRuns {

        @Test
        void aSecondRequestIsAConflict() {
            UUID userId = UUID.randomUUID();
            String key = key();
            idempotency.claim(userId, key, FINGERPRINT, Answer.class);

            assertThatThrownBy(() -> idempotency.claim(userId, key, FINGERPRINT, Answer.class))
                    .isInstanceOf(PaymentExceptions.IdempotencyKeyInFlight.class);
        }

        /** Every racer passes "is the key free?" at once; only the one Redis lets in may charge. */
        @Test
        void racingRequestsLetExactlyOneThrough() throws Exception {
            UUID userId = UUID.randomUUID();
            String key = key();

            List<String> outcomes = race(8, () -> {
                try {
                    return idempotency.claim(userId, key, FINGERPRINT, Answer.class).isEmpty() ? "claimed" : "replayed";
                } catch (PaymentExceptions.IdempotencyKeyInFlight conflict) {
                    return "conflict";
                }
            });

            assertThat(outcomes).filteredOn("claimed"::equals).hasSize(1);
            assertThat(outcomes).filteredOn(outcome -> !outcome.equals("claimed")).containsOnly("conflict");
        }

        /** A different request is refused outright, rather than told to retry what it should not. */
        @Test
        void aDifferentRequestUnderTheSameKeyIsRefusedAtOnce() {
            UUID userId = UUID.randomUUID();
            String key = key();
            idempotency.claim(userId, key, FINGERPRINT, Answer.class);

            assertThatThrownBy(() -> idempotency.claim(userId, key, "99.00 EUR", Answer.class))
                    .isInstanceOf(PaymentExceptions.IdempotencyKeyReused.class);
        }

        /** Released after a failure that changed nothing, the key is usable again. */
        @Test
        void aReleasedKeyCanBeClaimedAgain() {
            UUID userId = UUID.randomUUID();
            String key = key();
            idempotency.claim(userId, key, FINGERPRINT, Answer.class);

            idempotency.release(userId, key);

            assertThat(idempotency.claim(userId, key, FINGERPRINT, Answer.class)).isEmpty();
        }
    }

    @Nested
    class OnceTheFirstRequestCompleted {

        @Test
        void theSameRequestGetsTheStoredResponse() {
            UUID userId = UUID.randomUUID();
            String key = key();
            Answer answer = new Answer(UUID.randomUUID(), "COMPLETED");
            idempotency.claim(userId, key, FINGERPRINT, Answer.class);
            idempotency.complete(userId, key, FINGERPRINT, answer);

            Optional<Answer> replayed = idempotency.claim(userId, key, FINGERPRINT, Answer.class);

            assertThat(replayed).contains(answer);
        }

        @Test
        void aDifferentRequestUnderTheSameKeyIsRefused() {
            UUID userId = UUID.randomUUID();
            String key = key();
            idempotency.claim(userId, key, FINGERPRINT, Answer.class);
            idempotency.complete(userId, key, FINGERPRINT, new Answer(UUID.randomUUID(), "COMPLETED"));

            assertThatThrownBy(() -> idempotency.claim(userId, key, "99.00 EUR", Answer.class))
                    .isInstanceOf(PaymentExceptions.IdempotencyKeyReused.class);
        }

        @Test
        void theStoredResponseExpires() {
            UUID userId = UUID.randomUUID();
            String key = key();
            idempotency.claim(userId, key, FINGERPRINT, Answer.class);

            idempotency.complete(userId, key, FINGERPRINT, new Answer(UUID.randomUUID(), "COMPLETED"));

            assertThat(secondsToLive(userId, key)).isPositive();
        }
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    /** The key format is the owner-prefix contract, so it is written out here rather than read from the service. */
    private long secondsToLive(UUID userId, String key) {
        return redis.getExpire("payment:idem:" + userId + ":" + key);
    }

    /** Runs the call from n threads released at once, and collects each answer. */
    private static <T> List<T> race(int n, Callable<T> call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return call.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
