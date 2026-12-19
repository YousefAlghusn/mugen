package com.mugen.payment.service;

import com.mugen.payment.entity.Payment;
import com.mugen.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/** The saga's database steps, each its own transaction, each reloading the payment by id. */
// A bean apart from the orchestrator so its calls cross the proxy: on `this`, @Transactional
// would never apply. Reloading means a step that rolled back leaves nothing stale behind.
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

    /**
     * Empty when the refund is now ours to make, otherwise the payment as it stands. The
     * timeout bounds the wait for a row lock whose connection died without Postgres noticing.
     */
    @Transactional(timeout = 10)
    public Optional<Payment> claimRefund(UUID paymentId, String chargeId) {
        return payments.claimRefund(paymentId, chargeId) == 1 ? Optional.empty() : Optional.of(find(paymentId));
    }

    @Transactional
    public Payment refunded(UUID paymentId) {
        Payment payment = find(paymentId);
        payment.refunded();
        return payment;
    }

    private Payment find(UUID paymentId) {
        return payments.findById(paymentId)
                .orElseThrow(() -> new IllegalStateException("Payment %s vanished mid-saga".formatted(paymentId)));
    }
}
