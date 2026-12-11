package com.mugen.payment.unit;

import com.mugen.payment.entity.Payment;
import com.mugen.payment.entity.PaymentStatus;
import com.mugen.test.UnitTest;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A payment leaves PENDING once, for one terminal state, and never moves again. */
@UnitTest
class PaymentTest {

    private static Payment pending() {
        return Payment.pending(UUID.randomUUID(), new BigDecimal("12.50"), "EUR");
    }

    @Nested
    class FromPending {

        @Test
        void completingKeepsTheCharge() {
            Payment payment = pending();

            payment.complete("ch_1");

            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
            assertThat(payment.getChargeId()).isEqualTo("ch_1");
            assertThat(payment.getFailureReason()).isNull();
        }

        @Test
        void aDeclineFailsWithNoCharge() {
            Payment payment = pending();

            payment.decline();

            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
            assertThat(payment.getFailureReason()).isEqualTo(Payment.FailureReason.DECLINED);
            assertThat(payment.getChargeId()).isNull();
        }

        @Test
        void aRefundFailsAndKeepsTheChargeItUndid() {
            Payment payment = pending();

            payment.refunded("ch_1");

            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
            assertThat(payment.getFailureReason()).isEqualTo(Payment.FailureReason.REFUNDED);
            assertThat(payment.getChargeId()).isEqualTo("ch_1");
        }
    }

    @Nested
    class OnceSettled {

        @Test
        void aCompletedPaymentCannotFail() {
            Payment payment = pending();
            payment.complete("ch_1");

            assertThatThrownBy(payment::decline).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> payment.refunded("ch_1")).isInstanceOf(IllegalStateException.class);
            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        }

        @Test
        void aFailedPaymentCannotComplete() {
            Payment payment = pending();
            payment.decline();

            assertThatThrownBy(() -> payment.complete("ch_1")).isInstanceOf(IllegalStateException.class);
            assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        }
    }
}
