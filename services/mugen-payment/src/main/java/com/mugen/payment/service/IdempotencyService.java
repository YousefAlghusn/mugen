package com.mugen.payment.service;

import com.mugen.payment.config.IdempotencyProperties;
import com.mugen.payment.exception.PaymentExceptions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;
import java.util.UUID;

/**
 * One request per Idempotency-Key: the first claims the key, a later one gets the
 * response the first produced. Keys are per caller, so one person's key never answers
 * with another person's payment.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IdempotencyService {

    private static final String KEY_PREFIX = "payment:idem:";

    private final StringRedisTemplate redis;
    private final JsonMapper json;
    private final IdempotencyProperties idempotencyProperties;

    /**
     * Empty means the caller now holds the key and must {@link #complete} or {@link #release} it.
     * SET NX decides between racing requests, so exactly one of them is told to go ahead.
     *
     * @param fingerprint what the request asked for; the same key with a different one is refused
     */
    public <T> Optional<T> claim(UUID userId, String key, String fingerprint, Class<T> responseType) {
        String redisKey = redisKey(userId, key);
        Boolean claimed = redis.opsForValue()
                .setIfAbsent(redisKey, write(new Entry(fingerprint, null)), idempotencyProperties.ttl());
        if (Boolean.TRUE.equals(claimed)) {
            return Optional.empty();
        }

        // Null if the holder released it or it expired in between: refuse, and a retry claims it.
        Entry earlier = read(redis.opsForValue().get(redisKey));
        if (earlier == null) {
            throw new PaymentExceptions.IdempotencyKeyInFlight();
        }
        // Before the in-flight check, so a different request is told at once not to retry.
        if (!earlier.fingerprint().equals(fingerprint)) {
            throw new PaymentExceptions.IdempotencyKeyReused();
        }
        if (earlier.inFlight()) {
            throw new PaymentExceptions.IdempotencyKeyInFlight();
        }
        log.debug("Replayed the stored response userId={}", userId);
        return Optional.of(json.treeToValue(earlier.response(), responseType));
    }

    /** Replaces the claim with the response, for the rest of the key's lifetime. */
    public void complete(UUID userId, String key, String fingerprint, Object response) {
        redis.opsForValue().set(redisKey(userId, key),
                write(new Entry(fingerprint, json.valueToTree(response))), idempotencyProperties.ttl());
    }

    /** Hands the key back after a failure that changed nothing, so the client can retry with it. */
    public void release(UUID userId, String key) {
        redis.delete(redisKey(userId, key));
    }

    private static String redisKey(UUID userId, String key) {
        return KEY_PREFIX + userId + ":" + key;
    }

    private String write(Entry entry) {
        return json.writeValueAsString(entry);
    }

    private Entry read(String value) {
        return value == null ? null : json.readValue(value, Entry.class);
    }

    /** What Redis holds under a key: the request's fingerprint and, once it has one, its response. */
    record Entry(String fingerprint, JsonNode response) {

        /** Either shape of "no response": the field left out, or written as null by a mapper that keeps nulls. */
        boolean inFlight() {
            return response == null || response.isNull();
        }
    }
}
