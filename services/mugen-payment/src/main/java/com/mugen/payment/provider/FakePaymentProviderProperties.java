package com.mugen.payment.provider;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;

/**
 * Binds {@code mugen.payment.fake-provider.*}.
 *
 * @param declineAbove a spending limit: any amount above it is declined, which is how a
 *                     caller — or a test — asks for a decline
 */
@Validated
@ConfigurationProperties(prefix = "mugen.payment.fake-provider")
public record FakePaymentProviderProperties(@NotNull @Positive BigDecimal declineAbove) {
}
