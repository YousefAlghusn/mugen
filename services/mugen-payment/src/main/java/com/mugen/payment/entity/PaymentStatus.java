package com.mugen.payment.entity;

/** Where a payment is in the saga. PENDING is the only state with a way out. */
public enum PaymentStatus {
    PENDING,
    COMPLETED,
    FAILED
}
