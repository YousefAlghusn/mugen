package com.mugen.payment.service;

import com.mugen.outbox.Outbox;
import com.mugen.payment.entity.Payment;
import com.mugen.shared.event.PaymentCompletedEvent;
import com.mugen.shared.event.Topics;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

/** The events mugen-payment owes the rest of the system, as rows in the shared outbox. */
@Service
@RequiredArgsConstructor
public class PaymentEventPublisher {

    private final Outbox outbox;

    /** Inside the payment's transaction — {@link Outbox#record} refuses to run outside one. */
    public void paymentCompleted(Payment payment) {
        // Keyed by the payer: their notifications arrive in the order their payments completed.
        outbox.record(Topics.PAYMENT_COMPLETED, payment.getUserId().toString(),
                new PaymentCompletedEvent(UUID.randomUUID(), payment.getId(), payment.getUserId(),
                        payment.getAmount(), payment.getCurrency(), Instant.now()));
    }
}
