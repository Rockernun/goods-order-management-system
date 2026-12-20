package com.rockernun.goodsorder.domain.order;

import jakarta.persistence.Entity;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentAttempt {

    private Long id;
    private long paymentAmount;
    private PaymentAttemptStatus status;
    private String pgTransactionId;

    PaymentAttempt(long paymentAmount) {
        this.paymentAmount = paymentAmount;
        this.status = PaymentAttemptStatus.REQUESTED;
    }

    void approve(String pgTransactionId) {
        if (status != PaymentAttemptStatus.REQUESTED) {
            throw new OrderStateTransitionException();
        }
        this.pgTransactionId = pgTransactionId;
        this.status = PaymentAttemptStatus.APPROVED;
    }

    void decline() {
        if (status != PaymentAttemptStatus.REQUESTED) {
            throw new OrderStateTransitionException();
        }
        this.status = PaymentAttemptStatus.DECLINED;
    }
}
