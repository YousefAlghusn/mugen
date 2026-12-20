package com.mugen.payment.integration;

import com.mugen.payment.dto.PaymentResponse;
import com.mugen.payment.exception.PaymentExceptions;
import com.mugen.payment.provider.FakePaymentProviderProperties;
import com.mugen.payment.service.PaymentService;
import com.mugen.test.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The promise of an Idempotency-Key on real Redis and Postgres: however often it is sent, one payment. */
@IntegrationTest
class IdempotentPaymentTest {

    @Autowired private PaymentService paymentService;
    @Autowired private FakePaymentProviderProperties fakePaymentProviderProperties;
    @Autowired private JdbcTemplate jdbc;

    private final UUID userId = UUID.randomUUID();
    private final String key = UUID.randomUUID().toString();

    @Test
    void aRepeatedRequestGetsTheFirstPaymentAndMakesNoOther() {
        PaymentResponse first = paymentService.pay(userId, key, new BigDecimal("12.50"), "EUR");
        PaymentResponse again = paymentService.pay(userId, key, new BigDecimal("12.50"), "EUR");

        assertThat(again).isEqualTo(first);
        assertThat(paymentsMade()).isEqualTo(1);
    }

    /** A client may write the same amount differently on a retry: that is still the same request. */
    @Test
    void theSameAmountWrittenDifferentlyIsTheSameRequest() {
        PaymentResponse first = paymentService.pay(userId, key, new BigDecimal("12.5"), "EUR");
        PaymentResponse again = paymentService.pay(userId, key, new BigDecimal("12.50"), "EUR");

        assertThat(again).isEqualTo(first);
    }

    /** Replaying here would answer 12.50 EUR to somebody who asked to pay something else. */
    @ParameterizedTest
    @CsvSource({"13.00, EUR", "12.50, USD"})
    void theSameKeyForADifferentPaymentIsRefused(BigDecimal amount, String currency) {
        paymentService.pay(userId, key, new BigDecimal("12.50"), "EUR");

        assertThatThrownBy(() -> paymentService.pay(userId, key, amount, currency))
                .isInstanceOf(PaymentExceptions.IdempotencyKeyReused.class);
        assertThat(paymentsMade()).isEqualTo(1);
    }

    @Test
    void aDeclinedPaymentStaysFailedHoweverOftenItIsRetried() {
        BigDecimal overTheLimit = fakePaymentProviderProperties.declineAbove().add(BigDecimal.ONE);

        for (int attempt = 0; attempt < 2; attempt++) {
            assertThatThrownBy(() -> paymentService.pay(userId, key, overTheLimit, "EUR"))
                    .isInstanceOf(PaymentExceptions.PaymentFailed.class);
        }
        assertThat(paymentsMade()).isEqualTo(1);
    }

    private int paymentsMade() {
        return jdbc.queryForObject("SELECT count(*) FROM payments WHERE user_id = ?", Integer.class, userId);
    }
}
