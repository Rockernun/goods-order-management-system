package com.rockernun.goodsorder.application.payment.port.required;

import com.rockernun.goodsorder.application.payment.port.provided.PgApprovalStatus;

/**
 * PG 승인 required 포트(ADR-0006, ADR-0020). 슬라이스 1의 어댑터는 PG 스텁이다 —
 * 요청받은 결과를 그대로 내고, 승인이면 PG 거래 ID를 생성한다.
 * <p>
 * PG 호출은 ADR-0015의 2단계 — DB 트랜잭션 **밖**에서 부른다. 호출 중 주문 행에 잠금이 없다.
 */
public interface ApprovePayment {

    PaymentApprovalResult approve(Long paymentAttemptId, long amount, PgApprovalStatus requestedStatus);
}
