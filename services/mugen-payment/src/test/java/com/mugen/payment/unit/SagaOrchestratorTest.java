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
import java.util.Optional;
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

    private final Payment settled = pending();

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

        assertOutcomeUnknown();
        verify(paymentLedger, never()).decline(any());
    }

    @Nested
    class WhenTheChargeCannotBeRecorded {

        @BeforeEach
        void chargedButNotRecorded() {
            when(paymentProvider.charge(PAYMENT_ID, AMOUNT, "EUR")).thenReturn(new ChargeResult.Approved(CHARGE_ID));
            when(paymentLedger.complete(PAYMENT_ID, CHARGE_ID)).thenThrow(new IllegalStateException("commit failed"));
        }

        @Test
        void theChargeIsRefundedAndThePaymentFails() {
            when(paymentLedger.claimRefund(PAYMENT_ID, CHARGE_ID)).thenReturn(Optional.empty());
            when(paymentLedger.refunded(PAYMENT_ID)).thenReturn(settled);

            assertThat(saga.run(USER_ID, AMOUNT, "EUR")).isSameAs(settled);
            verify(paymentProvider).refund(CHARGE_ID);
        }

        /** A commit can fail on this side after the database committed: that payment is never refunded. */
        @Test
        void aPaymentThatCompletedDespiteTheErrorIsNotRefunded() {
            Payment completed = pending();
            completed.complete(CHARGE_ID);
            when(paymentLedger.claimRefund(PAYMENT_ID, CHARGE_ID)).thenReturn(Optional.of(completed));

            assertThat(saga.run(USER_ID, AMOUNT, "EUR")).isSameAs(completed);
            verify(paymentProvider, never()).refund(any());
        }

        @Test
        void aPaymentInAnyOtherStatusIsNotRefundedAndLeavesTheOutcomeUnknown() {
            Payment failed = pending();
            failed.decline();
            when(paymentLedger.claimRefund(PAYMENT_ID, CHARGE_ID)).thenReturn(Optional.of(failed));

            assertOutcomeUnknown();
            verify(paymentProvider, never()).refund(any());
        }

        /** Nobody can say whether it completed, so nothing is undone and money may stand. */
        @Test
        void aRefundThatCannotBeClaimedIsNotMadeAndLeavesTheOutcomeUnknown() {
            when(paymentLedger.claimRefund(PAYMENT_ID, CHARGE_ID)).thenThrow(new IllegalStateException("database down"));

            assertOutcomeUnknown();
            verify(paymentProvider, never()).refund(any());
        }

        /** Charged, unrecorded and not given back: money stands. */
        @Test
        void aFailedRefundLeavesTheOutcomeUnknown() {
            when(paymentLedger.claimRefund(PAYMENT_ID, CHARGE_ID)).thenReturn(Optional.empty());
            doThrow(new IllegalStateException("provider down")).when(paymentProvider).refund(CHARGE_ID);

            assertOutcomeUnknown();
            verify(paymentLedger, never()).refunded(any());
        }

        /** Refunded but not recorded: no money stands, so this must not claim the outcome is unknown. */
        @Test
        void aRefundThatCannotBeRecordedIsAPlainFailure() {
            when(paymentLedger.claimRefund(PAYMENT_ID, CHARGE_ID)).thenReturn(Optional.empty());
            IllegalStateException databaseDown = new IllegalStateException("database down");
            when(paymentLedger.refunded(PAYMENT_ID)).thenThrow(databaseDown);

            assertThatThrownBy(() -> saga.run(USER_ID, AMOUNT, "EUR")).isSameAs(databaseDown);
        }
    }

    private static Payment pending() {
        return Payment.pending(USER_ID, AMOUNT, "EUR");
    }

    /** The payment it names is how support finds the money that may stand. */
    private void assertOutcomeUnknown() {
        assertThatThrownBy(() -> saga.run(USER_ID, AMOUNT, "EUR"))
                .isInstanceOfSatisfying(PaymentExceptions.OutcomeUnknown.class,
                        unknown -> assertThat(unknown.getPaymentId()).isEqualTo(PAYMENT_ID));
    }
}
