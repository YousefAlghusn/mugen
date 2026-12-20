package com.mugen.payment.unit;

import com.mugen.payment.dto.PaymentResponse;
import com.mugen.payment.entity.Payment;
import com.mugen.payment.exception.PaymentExceptions;
import com.mugen.payment.service.IdempotencyService;
import com.mugen.payment.service.PaymentService;
import com.mugen.payment.service.SagaOrchestrator;
import com.mugen.test.UnitTest;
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
 * What a failure does to the Idempotency-Key. Releasing it is what allows a second
 * charge, so whether it is released is the behaviour verified here.
 */
@UnitTest
class PaymentServiceTest {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final String KEY = "key-1";
    private static final BigDecimal AMOUNT = new BigDecimal("12.50");

    @Mock private IdempotencyService idempotencyService;
    @Mock private SagaOrchestrator sagaOrchestrator;
    @InjectMocks private PaymentService paymentService;

    /** Money may stand: handing the key back would let a retry charge again. */
    @Test
    void anUnknownOutcomeKeepsTheKey() {
        when(sagaOrchestrator.run(USER_ID, AMOUNT, "EUR"))
                .thenThrow(new PaymentExceptions.OutcomeUnknown(UUID.randomUUID(), new IllegalStateException()));

        assertThatThrownBy(this::pay).isInstanceOf(PaymentExceptions.OutcomeUnknown.class);
        verify(idempotencyService, never()).release(any(), any());
    }

    @Test
    void aFailureThatMovedNoMoneyHandsTheKeyBack() {
        IllegalStateException databaseDown = new IllegalStateException("database down");
        when(sagaOrchestrator.run(USER_ID, AMOUNT, "EUR")).thenThrow(databaseDown);

        assertThatThrownBy(this::pay).isSameAs(databaseDown);
        verify(idempotencyService).release(USER_ID, KEY);
    }

    @Test
    void aKeyThatCannotBeHandedBackDoesNotHideTheFailure() {
        IllegalStateException databaseDown = new IllegalStateException("database down");
        IllegalStateException redisDown = new IllegalStateException("redis down");
        when(sagaOrchestrator.run(USER_ID, AMOUNT, "EUR")).thenThrow(databaseDown);
        doThrow(redisDown).when(idempotencyService).release(USER_ID, KEY);

        assertThatThrownBy(this::pay).isSameAs(databaseDown).hasSuppressedException(redisDown);
    }

    /** The payer was charged: an error here would tell them otherwise. */
    @Test
    void aCompletedPaymentIsReturnedEvenIfItsResponseCannotBeStored() {
        Payment completed = Payment.pending(USER_ID, AMOUNT, "EUR");
        completed.complete("ch_1");
        when(sagaOrchestrator.run(USER_ID, AMOUNT, "EUR")).thenReturn(completed);
        doThrow(new IllegalStateException("redis down")).when(idempotencyService).complete(any(), any(), any(), any());

        assertThat(pay()).isEqualTo(PaymentResponse.from(completed));
        verify(idempotencyService, never()).release(any(), any());
    }

    private PaymentResponse pay() {
        return paymentService.pay(USER_ID, KEY, AMOUNT, "EUR");
    }
}
