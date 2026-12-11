package com.mugen.payment.service;

import com.mugen.payment.entity.Payment;
import com.mugen.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * The saga's database steps, each its own transaction. A bean of its own so the
 * orchestrator's calls cross the proxy: called on {@code this}, {@code @Transactional}
 * would never apply. Every step reloads the payment by id, so a step that rolled back
 * leaves nothing stale in memory for the next one to trip on.
 */
@Service
@RequiredArgsConstructor
public class PaymentLedger {

    private final PaymentRepository payments;
    private final PaymentEventPublisher events;

    /** Committed before the provider is called, so no charge is ever without a row that names it. */
    @Transactional
    public UUID open(UUID userId, BigDecimal amount, String currency) {
        return payments.save(Payment.pending(userId, amount, currency)).getId();
    }

    /** The row and its event commit together or not at all. */
    @Transactional
    public Payment complete(UUID paymentId, String chargeId) {
        Payment payment = find(paymentId);
        payment.complete(chargeId);
        events.paymentCompleted(payment);
        return payment;
    }

    @Transactional
    public Payment decline(UUID paymentId) {
        Payment payment = find(paymentId);
        payment.decline();
        return payment;
    }

    @Transactional
    public Payment refunded(UUID paymentId, String chargeId) {
        Payment payment = find(paymentId);
        payment.refunded(chargeId);
        return payment;
    }

    private Payment find(UUID paymentId) {
        return payments.findById(paymentId)
                .orElseThrow(() -> new IllegalStateException("Payment %s vanished mid-saga".formatted(paymentId)));
    }
}
