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
 * 승인 경로의 UPDATE 순서는 ADR-0014의 결정으로 "구매 현황 → 주문·시도(orderStore.flush()로
 * UPDATE를 지금 보냄) → 한정 판매". orderStore.flush()가 없으면 save(managed)는 SQL을
 * 안 보내 Hibernate dirty check가 커밋 시점까지 UPDATE를 미룬다. 그러면 한정 판매 UPDATE가
 * orders를 건드리지 않아 autoflush도 안 돌고, 결과적으로 가장 붐비는 limited_sale 행의 잠금을
 * 더 오래 쥐게 된다.
 * 3단계 실패 시의 로그는 RequestPaymentService가 남긴다 — 이 자리에서는 Order.applyPaymentApproval()
 * 이 결제 시도를 메모리에서 APPROVED로 바꿔 둔 뒤라 "REQUESTED 결제 시도"를 찾아 id를 얻을 수 없다.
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
            int bpUpdated = buyerPurchaseStore.confirmPayment(
                    order.getLimitedSaleId(), order.getBuyerId(), order.getOrderQuantity());
            if (bpUpdated == 0) {
                throw new IllegalStateException(
                        "결제 반영에서 구매 현황의 확보가 없다: order=" + orderId);
            }

            order.applyPaymentApproval(result.pgTransactionId());
            orderStore.flush();

            int saleUpdated = saleStore.confirmPayment(
                    order.getLimitedSaleId(), order.getOrderQuantity());
            if (saleUpdated == 0) {
                throw new IllegalStateException(
                        "결제 반영에서 한정 판매의 확보가 없다: order=" + orderId);
            }
        } else {
            order.applyPaymentDecline();
            orderStore.flush();
        }

        return order.getStatus();
    }
}
