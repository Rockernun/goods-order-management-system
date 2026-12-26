package com.rockernun.goodsorder.application.payment.port.provided;

import com.rockernun.goodsorder.domain.order.OrderStatus;

/**
 * 결제하기 유스케이스의 결과. 거부 사유는 예외로 올라오고, 이 값은 "결제 시도가 끝까지 돌았다"의 결과만 담는다.
 * <ul>
 *   <li>APPROVED 결과: 주문 상태가 PAID로 바뀌고 수량이 pending → confirmed로 옮겨진다.</li>
 *   <li>DECLINED 결과: 주문 상태는 PENDING_PAYMENT 그대로, 결제 시도만 DECLINED로 남는다.</li>
 * </ul>
 */
public record PaymentRequested(
        Long paymentAttemptId,
        PgApprovalStatus pgApprovalStatus,
        OrderStatus orderStatus
) {
}
