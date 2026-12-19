package com.mugen.payment.integration;

import com.mugen.outbox.OutboxEvent;
import com.mugen.outbox.OutboxEventRepository;
import com.mugen.payment.entity.Payment;
import com.mugen.payment.entity.PaymentStatus;
import com.mugen.payment.provider.FakePaymentProvider;
import com.mugen.payment.provider.FakePaymentProviderProperties;
import com.mugen.payment.repository.PaymentRepository;
import com.mugen.payment.service.PaymentEventPublisher;
import com.mugen.payment.service.PaymentLedger;
import com.mugen.payment.service.SagaOrchestrator;
import com.mugen.shared.event.Topics;
import com.mugen.test.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

/**
 * The paths of the saga against the real database, outbox and fake provider:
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
    @Autowired private PaymentLedger paymentLedger;
    @Autowired private PaymentRepository payments;
    @Autowired private OutboxEventRepository outboxEvents;
    @Autowired private FakePaymentProvider provider;
    @Autowired private FakePaymentProviderProperties fakePaymentProviderProperties;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TransactionTemplate transaction;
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

    /**
     * A connection lost mid-COMMIT: the saga sees the completion fail while the database is
     * still committing it. The test's own transaction plays that commit and holds the row;
     * the saga must wait for it and find the payment completed, not read PENDING and refund.
     */
    @Test
    void aCompletionStillCommittingIsWaitedForAndNotRefunded() throws Exception {
        UUID userId = UUID.randomUUID();
        CompletableFuture<Payment> charged = new CompletableFuture<>();
        CountDownLatch commitUnderWay = new CountDownLatch(1);
        doAnswer(invocation -> {
            charged.complete(invocation.getArgument(0));
            commitUnderWay.await(30, TimeUnit.SECONDS);
            throw new IllegalStateException("simulated connection lost mid-commit");
        }).doCallRealMethod().when(events).paymentCompleted(any());

        CompletableFuture<Payment> running = CompletableFuture.supplyAsync(() -> saga.run(userId, AMOUNT, "EUR"));
        Payment completing = charged.get(30, TimeUnit.SECONDS);
        try {
            transaction.executeWithoutResult(status -> {
                paymentLedger.complete(completing.getId(), completing.getChargeId());
                payments.flush();
                Integer thisBackend = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                commitUnderWay.countDown();
                await().until(() -> isBlockingAnother(thisBackend));
            });
        } finally {
            commitUnderWay.countDown();
        }

        assertThat(running.get(30, TimeUnit.SECONDS).getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(payments.findById(completing.getId()).orElseThrow().getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(provider.chargesFor(completing.getId()))
                .singleElement()
                .satisfies(charge -> assertThat(charge.refunded()).isFalse());
        assertThat(completedEventsFor(userId)).hasSize(1);
    }

    /** Only the saga can be queued behind this backend: it alone knows the row the test holds. */
    private boolean isBlockingAnother(int backend) {
        return jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE ? = ANY(pg_blocking_pids(pid))",
                Integer.class, backend) > 0;
    }

    /** This payer's events only: other tests' rows share the table. */
    private List<OutboxEvent> completedEventsFor(UUID userId) {
        return outboxEvents.findAll().stream()
                .filter(event -> event.getTopic().equals(Topics.PAYMENT_COMPLETED))
                .filter(event -> event.getMessageKey().equals(userId.toString()))
                .toList();
    }
}
