package com.rockernun.goodsorder.application.payment;

import com.rockernun.goodsorder.application.order.port.required.BuyerPurchaseStore;
import com.rockernun.goodsorder.application.order.port.required.LimitedSaleStore;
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
 * 승인 경로의 UPDATE 순서는 ADR-0014의 결정으로 "구매 현황 → 주문(cascade로 결제 시도) → 한정 판매".
 * 가장 붐비는 limited_sale 행의 잠금을 가장 짧게 쥔다.
 */
@Component
class ApplyPaymentTransaction {

    private final OrderStore orderStore;
    private final BuyerPurchaseStore buyerPurchaseStore;
    private final LimitedSaleStore saleStore;

    ApplyPaymentTransaction(
            OrderStore orderStore,
            BuyerPurchaseStore buyerPurchaseStore,
            LimitedSaleStore saleStore) {
        this.orderStore = orderStore;
        this.buyerPurchaseStore = buyerPurchaseStore;
        this.saleStore = saleStore;
    }

    @Transactional
    public OrderStatus apply(Long orderId, PaymentApprovalResult result) {
        Order order = orderStore.findById(orderId).orElseThrow();

        if (result.status() == PgApprovalStatus.APPROVED) {
            // 1. 구매 현황 pending → confirmed
            int bpUpdated = buyerPurchaseStore.confirmPayment(
                    order.getLimitedSaleId(), order.getBuyerId(), order.getOrderQuantity());

            if (bpUpdated == 0) {
                throw new IllegalStateException(
                        "결제 반영에서 구매 현황의 확보가 없다: order=" + orderId);
            }

            // 2. 주문 + 결제 시도 (R8: 결제 시도 APPROVED, 주문 PAID)
            order.applyPaymentApproval(result.pgTransactionId());

            orderStore.save(order);

            // 3. 한정 판매 pending → confirmed
            int saleUpdated = saleStore.confirmPayment(
                    order.getLimitedSaleId(), order.getOrderQuantity());

            if (saleUpdated == 0) {
                throw new IllegalStateException(
                        "결제 반영에서 한정 판매의 확보가 없다: order=" + orderId);
            }
        } else {
            // R9: 주문 상태는 결제 대기에 남는다. 결제 시도만 DECLINED.
            order.applyPaymentDecline();

            orderStore.save(order);
        }

        return order.getStatus();
    }
}
