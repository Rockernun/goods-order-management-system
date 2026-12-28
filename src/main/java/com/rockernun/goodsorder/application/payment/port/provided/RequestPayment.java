package com.rockernun.goodsorder.application.payment.port.provided;

import com.rockernun.goodsorder.domain.shared.BuyerId;

/**
 * 결제하기 유스케이스의 provided 포트(ADR-0020).
 * ADR-0015의 세 단계로 흐른다 — 결제 시도 선커밋(1단계) → PG 호출(2단계, 트랜잭션 밖) → 결제 반영(3단계).
 */
public interface RequestPayment {

    PaymentRequested request(BuyerId buyerId, Long orderId, PgApprovalStatus pgOutcome);
}
