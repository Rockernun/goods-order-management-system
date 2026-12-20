package com.rockernun.goodsorder.domain.order;

import jakarta.persistence.Entity;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentAttempt {

    // 도메인 필드에 initializer를 두지 않는다. 기본값은 생성자에서만 세팅한다.
    // 이유는 ADR-0018 결과 절 참고(Hibernate의 merge-cascade 없는 자식 복제본과 섞여 조용한 침해를 만든다).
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
