package com.rockernun.goodsorder.application.payment;

import com.rockernun.goodsorder.application.order.port.required.OrderStore;
import com.rockernun.goodsorder.application.payment.port.provided.PgApprovalStatus;
import com.rockernun.goodsorder.application.payment.port.required.PaymentApprovalResult;
import com.rockernun.goodsorder.domain.order.Order;
import com.rockernun.goodsorder.domain.order.OrderStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * ADR-0015의 3단계 — 결제 반영(R17). PG 결과를 받아 짧은 트랜잭션 하나에서 결제 시도 상태,
 * 주문 상태, 한정 판매·구매 현황 수량을 모두 바꾼다.
 * 지금은 거절 경로만 채웠다. 승인 경로(APPROVED)는 AC-2.5·2.6에서 채운다.
 */
@Component
class ApplyPaymentTransaction {

    private final OrderStore orderStore;

    ApplyPaymentTransaction(OrderStore orderStore) {
        this.orderStore = orderStore;
    }

    @Transactional
    public OrderStatus apply(Long orderId, PaymentApprovalResult result) {
        Order order = orderStore.findById(orderId).orElseThrow();

        if (result.status() == PgApprovalStatus.APPROVED) {
            // AC-2.5·2.6에서 채운다: order.applyPaymentApproval(result.pgTransactionId());
            // 그 뒤 LimitedSale·BuyerPurchase의 confirmPayment 어댑터 UPDATE 호출.
            throw new UnsupportedOperationException("AC-2.5·2.6 승인 경로에서 채운다.");
        }

        order.applyPaymentDecline();  // R9: 주문은 PENDING_PAYMENT 그대로, 결제 시도만 DECLINED
        orderStore.save(order);

        return order.getStatus();
    }
}
