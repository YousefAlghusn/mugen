package com.mugen.payment.dto;

import com.mugen.payment.entity.Payment;
import com.mugen.payment.entity.PaymentStatus;

import java.math.BigDecimal;
import java.util.UUID;

/** A settled payment, as its payer sees it and as its Idempotency-Key replays it. */
public record PaymentResponse(UUID paymentId, PaymentStatus status, BigDecimal amount, String currency) {

    public static PaymentResponse from(Payment payment) {
        return new PaymentResponse(payment.getId(), payment.getStatus(), payment.getAmount(), payment.getCurrency());
    }
}
