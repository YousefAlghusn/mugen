package com.mugen.payment.integration;

import com.mugen.outbox.OutboxEvent;
import com.mugen.outbox.OutboxEventRepository;
import com.mugen.payment.entity.Payment;
import com.mugen.payment.repository.PaymentRepository;
import com.mugen.payment.service.PaymentEventPublisher;
import com.mugen.shared.event.PaymentCompletedEvent;
import com.mugen.shared.event.Topics;
import com.mugen.test.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What notification will read: the event a completed payment leaves in the outbox, as
 * the consumer will deserialize it. Through the real outbox, because the row and its
 * serialized payload are the contract.
 */
@IntegrationTest
class PaymentEventPublisherTest {

    @Autowired private PaymentEventPublisher events;
    @Autowired private PaymentRepository payments;
    @Autowired private OutboxEventRepository outboxEvents;
    @Autowired private TransactionTemplate transaction;
    @Autowired private JsonMapper json;

    @Test
    void aCompletedPaymentIsAnnouncedToItsPayer() {
        UUID userId = UUID.randomUUID();
        Payment payment = transaction.execute(status -> {
            Payment completed = Payment.pending(userId, new BigDecimal("12.50"), "EUR");
            completed.complete("ch_1");
            payments.save(completed);
            events.paymentCompleted(completed);
            return completed;
        });

        OutboxEvent row = outboxEvents.findAll().stream()
                .filter(event -> event.getMessageKey().equals(userId.toString()))
                .findFirst().orElseThrow();
        PaymentCompletedEvent event = json.readValue(row.getPayloadJson(), PaymentCompletedEvent.class);

        assertThat(row.getTopic()).isEqualTo(Topics.PAYMENT_COMPLETED);
        assertThat(event.paymentId()).isEqualTo(payment.getId()).isNotNull();
        assertThat(event.userId()).isEqualTo(userId);
        assertThat(event.amount()).isEqualByComparingTo("12.50");
        assertThat(event.currency()).isEqualTo("EUR");
        assertThat(event.eventId()).isEqualTo(row.getId());
    }
}
