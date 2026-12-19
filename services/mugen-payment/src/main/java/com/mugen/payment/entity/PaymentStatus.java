package com.mugen.payment.entity;

/** Where a payment is in the saga: PENDING and REFUNDING are under way, the other two are final. */
public enum PaymentStatus {
    PENDING,
    REFUNDING,
    COMPLETED,
    FAILED
}
