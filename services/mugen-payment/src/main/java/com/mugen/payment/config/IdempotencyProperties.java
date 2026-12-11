package com.mugen.payment.config;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Binds {@code mugen.payment.idempotency.*}.
 *
 * @param ttl how long a key is held: the claim while its request runs, then the response it
 *            produced. The claim gets the full ttl too, so a request that dies mid-flight blocks
 *            its key rather than letting a retry charge a second time
 */
@Validated
@ConfigurationProperties(prefix = "mugen.payment.idempotency")
public record IdempotencyProperties(@NotNull Duration ttl) {
}
