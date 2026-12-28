package com.rockernun.goodsorder.application.payment.port.provided;

import com.rockernun.goodsorder.domain.order.OrderStatus;

/**
 * 결제하기 유스케이스의 결과. 거부 사유는 예외로 올라오고, 이 값은 "결제 시도가 끝까지 돌았다"의 결과만 담는다.
 *
 * {@code orderStatus}는 결제 반영과 출고 요청까지 반영한 주문의 마지막 상태다(ADR-0016).
 * APPROVED + 출고 접수 성공: OUTBOUND_REQUESTED.
 * APPROVED + 출고 요청 실패 또는 접수 뒤 상태 변경 실패: PAID(Spec 01 받아들인 한계 1).
 * DECLINED: PENDING_PAYMENT 그대로, 결제 시도만 DECLINED.
 */
public record PaymentRequested(
        Long paymentAttemptId,
        PgApprovalStatus pgApprovalStatus,
        OrderStatus orderStatus
) {
}
