package com.mugen.payment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** One payment attempt by one user: written PENDING before the provider is called, settled once. */
@Entity
@Table(name = "payments")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED) // Required by JPA.
public class Payment {

    /** Why a payment failed: the provider said no, or it said yes and the charge was refunded. */
    public enum FailureReason {
        DECLINED,
        REFUNDED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "amount", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private PaymentStatus status;

    @Column(name = "charge_id", length = 64)
    private String chargeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "failure_reason", length = 16)
    private FailureReason failureReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    private Payment(UUID userId, BigDecimal amount, String currency) {
        this.userId = userId;
        this.amount = amount;
        this.currency = currency;
        this.status = PaymentStatus.PENDING;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public static Payment pending(UUID userId, BigDecimal amount, String currency) {
        return new Payment(userId, amount, currency);
    }

    public void complete(String chargeId) {
        Objects.requireNonNull(chargeId);
        move(PaymentStatus.PENDING, PaymentStatus.COMPLETED);
        this.chargeId = chargeId;
    }

    public void decline() {
        move(PaymentStatus.PENDING, PaymentStatus.FAILED);
        this.failureReason = FailureReason.DECLINED;
    }

    /** Ends a refund already claimed, which is what recorded the charge it undid. */
    public void refunded() {
        move(PaymentStatus.REFUNDING, PaymentStatus.FAILED);
        this.failureReason = FailureReason.REFUNDED;
    }

    /** A move from any other status would overwrite an outcome already decided. */
    private void move(PaymentStatus from, PaymentStatus to) {
        if (status != from) {
            throw new IllegalStateException("Payment %s is %s, not %s".formatted(id, status, from));
        }
        this.status = to;
    }

    @PreUpdate
    void touch() {
        this.updatedAt = Instant.now();
    }
}
