package com.rockernun.goodsorder.application.payment;

import com.rockernun.goodsorder.application.order.port.required.BuyerPurchaseStore;
import com.rockernun.goodsorder.application.order.port.required.LimitedSaleStore;
import com.rockernun.goodsorder.application.order.port.required.OrderStore;
import com.rockernun.goodsorder.application.payment.port.provided.PgApprovalStatus;
import com.rockernun.goodsorder.application.payment.port.required.PaymentApprovalResult;
import com.rockernun.goodsorder.domain.order.Order;
import com.rockernun.goodsorder.domain.order.OrderStatus;
import com.rockernun.goodsorder.domain.order.PaymentAttempt;
import com.rockernun.goodsorder.domain.order.PaymentAttemptStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * ADR-0015의 3단계 — 결제 반영(R17). PG 결과를 받아 짧은 트랜잭션 하나에서 결제 시도 상태,
 * 주문 상태, 한정 판매·구매 현황 수량을 모두 바꾼다.
 * 승인 경로의 UPDATE 순서는 ADR-0014의 결정으로 "구매 현황 → 주문·시도 (orderStore.flush())
 * → 한정 판매". 가장 붐비는 limited_sale 행의 잠금을 가장 짧게 쥔다. orderStore.flush()는
 * save(managed)가 SQL을 안 보내는 자리를 짚는다 — 이 flush가 없으면 Order·PaymentAttempt
 * UPDATE·INSERT가 커밋 시점에야 나가 뒤의 saleStore.confirmPayment 실패와 함께 롤백되는
 * 의도가 보이지 않는다.
 * 3단계가 실패하면 PG 거래 ID가 롤백과 함께 사라진다. 슬라이스 3에서 PG에 다시 조회하려면
 * (주문 ID, 결제 시도 ID, PG 거래 ID)의 연결을 알아야 하므로 커밋 전에 로그로 남긴다.
 */
@Component
class ApplyPaymentTransaction {

    private static final Logger log = LoggerFactory.getLogger(ApplyPaymentTransaction.class);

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

        try {
            if (result.status() == PgApprovalStatus.APPROVED) {
                // 1. 구매 현황 pending → confirmed
                int bpUpdated = buyerPurchaseStore.confirmPayment(
                        order.getLimitedSaleId(), order.getBuyerId(), order.getOrderQuantity());
                if (bpUpdated == 0) {
                    throw new IllegalStateException(
                            "결제 반영에서 구매 현황의 확보가 없다: order=" + orderId);
                }

                // 2. 주문 + 결제 시도 (R8). save(managed)는 SQL을 안 보내므로 flush()로 UPDATE·INSERT를 지금 보낸다.
                order.applyPaymentApproval(result.pgTransactionId());
                orderStore.flush();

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
                orderStore.flush();
            }
        } catch (RuntimeException e) {
            Long inProgressId = order.getPaymentAttempts().stream()
                    .filter(a -> a.getStatus() == PaymentAttemptStatus.REQUESTED)
                    .findFirst()
                    .map(PaymentAttempt::getId)
                    .orElse(null);
            log.error("결제 반영 실패: orderId={} paymentAttemptId={} pgTransactionId={}",
                    orderId, inProgressId, result.pgTransactionId(), e);
            throw e;
        }

        return order.getStatus();
    }
}
