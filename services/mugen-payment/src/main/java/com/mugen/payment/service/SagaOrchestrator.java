package com.mugen.payment.service;

import com.mugen.payment.entity.Payment;
import com.mugen.payment.entity.PaymentStatus;
import com.mugen.payment.exception.PaymentExceptions;
import com.mugen.payment.provider.ChargeResult;
import com.mugen.payment.provider.PaymentProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/** One payment, start to finish: PENDING, the provider, then COMPLETED with its event or FAILED. */
// Returns a settled payment or throws. OutcomeUnknown means money may have moved; any other
// exception means none did — PaymentService decides the Idempotency-Key's fate on exactly that.
@Slf4j
@Service
@RequiredArgsConstructor
public class SagaOrchestrator {

    private final PaymentProvider paymentProvider;
    private final PaymentLedger paymentLedger;

    public Payment run(UUID userId, BigDecimal amount, String currency) {
        UUID paymentId = paymentLedger.open(userId, amount, currency);

        ChargeResult result;
        try {
            result = paymentProvider.charge(paymentId, amount, currency);
        } catch (RuntimeException unknown) {
            throw new PaymentExceptions.OutcomeUnknown(paymentId, unknown);
        }

        return switch (result) {
            case ChargeResult.Declined declined -> declined(paymentId);
            case ChargeResult.Approved approved -> completeOrRefund(paymentId, approved.chargeId());
        };
    }

    private Payment declined(UUID paymentId) {
        Payment payment = paymentLedger.decline(paymentId);
        log.info("Payment declined paymentId={}", paymentId);
        return payment;
    }

    private Payment completeOrRefund(UUID paymentId, String chargeId) {
        try {
            Payment payment = paymentLedger.complete(paymentId, chargeId);
            log.info("Payment completed paymentId={}", paymentId);
            return payment;
        } catch (RuntimeException recordFailed) {
            log.warn("Payment charged but recording it failed paymentId={} chargeId={}", paymentId, chargeId, recordFailed);
            return refundUnlessCompleted(paymentId, chargeId, recordFailed);
        }
    }

    /**
     * A failed commit does not prove a rollback, so the refund is claimed on the row first.
     * No claim, no refund: the payment may have completed.
     */
    private Payment refundUnlessCompleted(UUID paymentId, String chargeId, RuntimeException recordFailed) {
        Optional<Payment> unclaimed;
        try {
            unclaimed = paymentLedger.claimRefund(paymentId, chargeId);
        } catch (RuntimeException claimFailed) {
            log.error("Refund not claimed, the charge may stand paymentId={} chargeId={}", paymentId, chargeId);
            claimFailed.addSuppressed(recordFailed);
            throw new PaymentExceptions.OutcomeUnknown(paymentId, claimFailed);
        }
        if (unclaimed.isEmpty()) {
            return refund(paymentId, chargeId);
        }

        Payment payment = unclaimed.get();
        if (payment.getStatus() != PaymentStatus.COMPLETED) {
            log.error("Refund not claimed, the charge may stand paymentId={} chargeId={} status={}",
                    paymentId, chargeId, payment.getStatus());
            throw new PaymentExceptions.OutcomeUnknown(paymentId, recordFailed);
        }
        log.info("Payment completed despite the error paymentId={} chargeId={}", paymentId, chargeId);
        return payment;
    }

    private Payment refund(UUID paymentId, String chargeId) {
        try {
            paymentProvider.refund(chargeId);
        } catch (RuntimeException refundFailed) {
            log.error("Refund failed, the charge may stand paymentId={} chargeId={}", paymentId, chargeId);
            throw new PaymentExceptions.OutcomeUnknown(paymentId, refundFailed);
        }
        try {
            Payment payment = paymentLedger.refunded(paymentId);
            log.warn("Payment refunded after a failed record paymentId={} chargeId={}", paymentId, chargeId);
            return payment;
        } catch (RuntimeException recordFailed) {
            log.error("Provider refund succeeded but was not recorded paymentId={} chargeId={}", paymentId, chargeId);
            throw recordFailed;
        }
    }
}
