package com.mugen.payment.unit;

import com.mugen.payment.entity.Payment;
import com.mugen.payment.exception.PaymentExceptions;
import com.mugen.payment.provider.ChargeResult;
import com.mugen.payment.provider.PaymentProvider;
import com.mugen.payment.service.PaymentLedger;
import com.mugen.payment.service.SagaOrchestrator;
import com.mugen.test.UnitTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The saga's decisions: which step follows which provider answer, and which failures
 * may have left money moved. Refunds are verified because the refund call is the
 * compensation; the database half of each path is SagaTest's.
 */
@UnitTest
class SagaOrchestratorTest {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID PAYMENT_ID = UUID.randomUUID();
    private static final BigDecimal AMOUNT = new BigDecimal("12.50");
    private static final String CHARGE_ID = "ch_1";

    @Mock private PaymentProvider paymentProvider;
    @Mock private PaymentLedger paymentLedger;
    @InjectMocks private SagaOrchestrator saga;

    private final Payment settled = Payment.pending(USER_ID, AMOUNT, "EUR");

    @BeforeEach
    void openedPending() {
        when(paymentLedger.open(USER_ID, AMOUNT, "EUR")).thenReturn(PAYMENT_ID);
    }

    @Test
    void aDeclineFailsThePaymentAndUndoesNothing() {
        when(paymentProvider.charge(PAYMENT_ID, AMOUNT, "EUR")).thenReturn(new ChargeResult.Declined());
        when(paymentLedger.decline(PAYMENT_ID)).thenReturn(settled);

        assertThat(saga.run(USER_ID, AMOUNT, "EUR")).isSameAs(settled);
        verify(paymentProvider, never()).refund(any());
    }

    @Test
    void anApprovedChargeCompletesThePayment() {
        when(paymentProvider.charge(PAYMENT_ID, AMOUNT, "EUR")).thenReturn(new ChargeResult.Approved(CHARGE_ID));
        when(paymentLedger.complete(PAYMENT_ID, CHARGE_ID)).thenReturn(settled);

        assertThat(saga.run(USER_ID, AMOUNT, "EUR")).isSameAs(settled);
        verify(paymentProvider, never()).refund(any());
    }

    /** A provider that errors may still have charged: that is never read as a decline. */
    @Test
    void aProviderErrorIsAnUnknownOutcomeNotADecline() {
        when(paymentProvider.charge(PAYMENT_ID, AMOUNT, "EUR")).thenThrow(new IllegalStateException("timeout"));

        assertThatThrownBy(() -> saga.run(USER_ID, AMOUNT, "EUR")).isInstanceOf(PaymentExceptions.OutcomeUnknown.class);
        verify(paymentLedger, never()).decline(any());
    }

    @Nested
    class WhenTheChargeCannotBeRecorded {

        @BeforeEach
        void chargedButNotRecorded() {
            when(paymentProvider.charge(PAYMENT_ID, AMOUNT, "EUR")).thenReturn(new ChargeResult.Approved(CHARGE_ID));
            when(paymentLedger.complete(PAYMENT_ID, CHARGE_ID)).thenThrow(new IllegalStateException("database down"));
        }

        @Test
        void theChargeIsRefundedAndThePaymentFails() {
            when(paymentLedger.refunded(PAYMENT_ID, CHARGE_ID)).thenReturn(settled);

            assertThat(saga.run(USER_ID, AMOUNT, "EUR")).isSameAs(settled);
            verify(paymentProvider).refund(CHARGE_ID);
        }

        /** Charged, unrecorded and not given back: the one state where money may stand. */
        @Test
        void aFailedRefundLeavesTheOutcomeUnknown() {
            doThrow(new IllegalStateException("provider down")).when(paymentProvider).refund(CHARGE_ID);

            assertThatThrownBy(() -> saga.run(USER_ID, AMOUNT, "EUR")).isInstanceOf(PaymentExceptions.OutcomeUnknown.class);
            verify(paymentLedger, never()).refunded(any(), any());
        }

        /** Refunded but still PENDING: no money stands, so this must not claim the outcome is unknown. */
        @Test
        void aRefundThatCannotBeRecordedIsAPlainFailure() {
            when(paymentLedger.refunded(PAYMENT_ID, CHARGE_ID)).thenThrow(new IllegalStateException("database down"));

            assertThatThrownBy(() -> saga.run(USER_ID, AMOUNT, "EUR"))
                    .isNotInstanceOf(PaymentExceptions.OutcomeUnknown.class)
                    .isInstanceOf(IllegalStateException.class);
        }
    }
}
