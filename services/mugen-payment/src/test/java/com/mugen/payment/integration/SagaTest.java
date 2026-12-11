package com.mugen.payment.integration;

import com.mugen.outbox.OutboxEvent;
import com.mugen.outbox.OutboxEventRepository;
import com.mugen.payment.entity.Payment;
import com.mugen.payment.entity.PaymentStatus;
import com.mugen.payment.provider.FakePaymentProvider;
import com.mugen.payment.provider.FakePaymentProviderProperties;
import com.mugen.payment.repository.PaymentRepository;
import com.mugen.payment.service.PaymentEventPublisher;
import com.mugen.payment.service.SagaOrchestrator;
import com.mugen.shared.event.Topics;
import com.mugen.test.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/**
 * The three paths of the saga against the real database, outbox and fake provider:
 * what is recorded, what is announced, and what the provider is left holding.
 * <p>
 * The publisher is a spy so the compensation path can make the completing transaction
 * fail for real, after its event row was written: only a real rollback shows that the
 * row and the event go together. It costs this class a context of its own, deliberately.
 */
@IntegrationTest
class SagaTest {

    private static final BigDecimal AMOUNT = new BigDecimal("12.50");

    @Autowired private SagaOrchestrator saga;
    @Autowired private PaymentRepository payments;
    @Autowired private OutboxEventRepository outboxEvents;
    @Autowired private FakePaymentProvider provider;
    @Autowired private FakePaymentProviderProperties fakePaymentProviderProperties;
    @MockitoSpyBean private PaymentEventPublisher events;

    @Test
    void anApprovedChargeCompletesThePaymentAndAnnouncesIt() {
        UUID userId = UUID.randomUUID();

        Payment payment = saga.run(userId, AMOUNT, "EUR");

        Payment stored = payments.findById(payment.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(provider.chargesFor(payment.getId()))
                .singleElement()
                .satisfies(charge -> {
                    assertThat(charge.chargeId()).isEqualTo(stored.getChargeId());
                    assertThat(charge.refunded()).isFalse();
                });
        assertThat(completedEventsFor(userId)).hasSize(1);
    }

    @Test
    void aDeclineFailsThePaymentWithNoChargeAndNoEvent() {
        UUID userId = UUID.randomUUID();
        BigDecimal overTheLimit = fakePaymentProviderProperties.declineAbove().add(BigDecimal.ONE);

        Payment payment = saga.run(userId, overTheLimit, "EUR");

        Payment stored = payments.findById(payment.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(stored.getFailureReason()).isEqualTo(Payment.FailureReason.DECLINED);
        assertThat(provider.chargesFor(payment.getId())).isEmpty();
        assertThat(completedEventsFor(userId)).isEmpty();
    }

    /**
     * The completing transaction writes its event and then fails: the event must go with
     * the row, the charge must be refunded, and the payment must end FAILED/REFUNDED.
     */
    @Test
    void aChargeThatCannotBeRecordedIsRefundedAndNeverAnnounced() {
        UUID userId = UUID.randomUUID();
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("simulated failure after the event was written");
        }).when(events).paymentCompleted(any());

        Payment payment = saga.run(userId, AMOUNT, "EUR");

        Payment stored = payments.findById(payment.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(stored.getFailureReason()).isEqualTo(Payment.FailureReason.REFUNDED);
        assertThat(provider.chargesFor(payment.getId()))
                .singleElement()
                .satisfies(charge -> {
                    assertThat(charge.chargeId()).isEqualTo(stored.getChargeId());
                    assertThat(charge.refunded()).isTrue();
                });
        assertThat(completedEventsFor(userId)).isEmpty();
    }

    /** This payer's events only: other tests' rows share the table. */
    private List<OutboxEvent> completedEventsFor(UUID userId) {
        return outboxEvents.findAll().stream()
                .filter(event -> event.getTopic().equals(Topics.PAYMENT_COMPLETED))
                .filter(event -> event.getMessageKey().equals(userId.toString()))
                .toList();
    }
}
