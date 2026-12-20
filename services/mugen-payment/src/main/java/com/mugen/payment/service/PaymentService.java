package com.mugen.payment.service;

import com.mugen.payment.dto.PaymentResponse;
import com.mugen.payment.entity.PaymentStatus;
import com.mugen.payment.exception.PaymentExceptions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.UUID;

/** A payment under an Idempotency-Key: made once, and answered the same way ever after. */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    private final IdempotencyService idempotencyService;
    private final SagaOrchestrator sagaOrchestrator;

    /** @throws PaymentExceptions.PaymentFailed if the payment failed, now or when the key was first used */
    public PaymentResponse pay(UUID userId, String idempotencyKey, BigDecimal amount, String currency) {
        // Normalised, so 12.5 and 12.50 are one request.
        String fingerprint = amount.stripTrailingZeros().toPlainString() + " " + currency;

        PaymentResponse payment = idempotencyService.claim(userId, idempotencyKey, fingerprint, PaymentResponse.class)
                .orElseGet(() -> {
                    PaymentResponse settled = settle(userId, idempotencyKey, amount, currency);
                    remember(userId, idempotencyKey, fingerprint, settled);
                    return settled;
                });

        if (payment.status() == PaymentStatus.FAILED) {
            throw new PaymentExceptions.PaymentFailed(payment.paymentId());
        }
        return payment;
    }

    private PaymentResponse settle(UUID userId, String idempotencyKey, BigDecimal amount, String currency) {
        try {
            return PaymentResponse.from(sagaOrchestrator.run(userId, amount, currency));
        } catch (PaymentExceptions.OutcomeUnknown moneyMayStand) {
            // The key stays claimed: handing it back would let a retry charge again.
            throw moneyMayStand;
        } catch (RuntimeException noMoneyMoved) {
            release(userId, idempotencyKey, noMoneyMoved);
            throw noMoneyMoved;
        }
    }

    private void release(UUID userId, String idempotencyKey, RuntimeException failure) {
        try {
            idempotencyService.release(userId, idempotencyKey);
        } catch (RuntimeException releaseFailed) {
            log.warn("Idempotency key not handed back, it stays claimed userId={}", userId);
            failure.addSuppressed(releaseFailed);
        }
    }

    /** The payment is settled either way, so failing to store its response must not fail the request. */
    private void remember(UUID userId, String idempotencyKey, String fingerprint, PaymentResponse settled) {
        try {
            idempotencyService.complete(userId, idempotencyKey, fingerprint, settled);
        } catch (RuntimeException notStored) {
            log.error("Payment settled but its response was not stored, its key stays claimed paymentId={}",
                    settled.paymentId(), notStored);
        }
    }
}
