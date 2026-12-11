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
            return recoverFromFailedRecord(paymentId, chargeId, recordFailed);
        }
    }

    /**
     * A failed commit does not prove a rollback: the connection can drop after the
     * database committed. So the row decides, read afresh: still PENDING is the one state
     * in which refunding is right; unreadable means nobody can say, and nothing is undone.
     */
    private Payment recoverFromFailedRecord(UUID paymentId, String chargeId, RuntimeException recordFailed) {
        Payment current;
        try {
            current = paymentLedger.current(paymentId);
        } catch (RuntimeException unreadable) {
            log.error("Payment charged, record unconfirmed and unreadable paymentId={} chargeId={}",
                    paymentId, chargeId, unreadable);
            throw new PaymentExceptions.OutcomeUnknown(paymentId, recordFailed);
        }
        if (current.getStatus() == PaymentStatus.COMPLETED) {
            log.warn("Payment completed despite a commit error paymentId={}", paymentId, recordFailed);
            return current;
        }
        log.warn("Payment charged but not recorded, refunding paymentId={} chargeId={}", paymentId, chargeId, recordFailed);
        return refund(paymentId, chargeId);
    }

    /** The compensation: the charge stood and the record of it did not, so the charge goes. */
    private Payment refund(UUID paymentId, String chargeId) {
        try {
            paymentProvider.refund(chargeId);
        } catch (RuntimeException refundFailed) {
            log.error("Refund failed, the charge may stand paymentId={} chargeId={}", paymentId, chargeId, refundFailed);
            throw new PaymentExceptions.OutcomeUnknown(paymentId, refundFailed);
        }
        try {
            Payment payment = paymentLedger.refunded(paymentId, chargeId);
            log.warn("Payment refunded after a failed record paymentId={} chargeId={}", paymentId, chargeId);
            return payment;
        } catch (RuntimeException recordFailed) {
            // No money stands, so this is a plain failure; the message is for the log only.
            throw new IllegalStateException("Payment %s: charge %s was refunded, but the refund was not recorded"
                    .formatted(paymentId, chargeId), recordFailed);
        }
    }
}
