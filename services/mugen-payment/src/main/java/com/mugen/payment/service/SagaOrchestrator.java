package com.mugen.payment.service;

import com.mugen.payment.entity.Payment;
import com.mugen.payment.exception.PaymentExceptions;
import com.mugen.payment.provider.ChargeResult;
import com.mugen.payment.provider.PaymentProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One payment, start to finish: PENDING, then the provider, then COMPLETED with its
 * event — or FAILED, with the charge refunded if the provider had already taken it.
 * <p>
 * Returns a settled payment, or throws. {@link PaymentExceptions.OutcomeUnknown} means
 * money may have moved; any other exception means none did.
 */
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
            log.warn("Payment charged but not recorded, refunding paymentId={} chargeId={}",
                    paymentId, chargeId, recordFailed);
            return refund(paymentId, chargeId);
        }
    }

    /** The compensation: the charge stood and the record of it did not, so the charge goes. */
    private Payment refund(UUID paymentId, String chargeId) {
        try {
            paymentProvider.refund(chargeId);
        } catch (RuntimeException refundFailed) {
            throw new PaymentExceptions.OutcomeUnknown(paymentId, refundFailed);
        }
        try {
            Payment payment = paymentLedger.refunded(paymentId, chargeId);
            log.info("Payment refunded after a failed record paymentId={} chargeId={}", paymentId, chargeId);
            return payment;
        } catch (RuntimeException recordFailed) {
            // No money stands, so this is a plain failure; the message is for the log only.
            throw new IllegalStateException("Payment %s was refunded but is still recorded PENDING".formatted(paymentId),
                    recordFailed);
        }
    }
}
