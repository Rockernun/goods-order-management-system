package com.rockernun.goodsorder.application.outbound;

import com.rockernun.goodsorder.application.order.port.required.LimitedSaleStore;
import com.rockernun.goodsorder.application.order.port.required.OrderStore;
import com.rockernun.goodsorder.application.outbound.port.provided.RequestOutbound;
import com.rockernun.goodsorder.application.outbound.port.required.AcceptOutbound;
import com.rockernun.goodsorder.domain.order.Order;
import com.rockernun.goodsorder.domain.order.OrderStatus;
import com.rockernun.goodsorder.domain.sale.LimitedSale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 출고 요청 유스케이스 구현(ADR-0016, ADR-0020 네이밍 관습).
 * 최상위 메서드는 {@code @Transactional(NEVER)} — WMS 호출이 바깥 트랜잭션에 들어가
 * 결제처럼 잠금 유지 상태로 외부 호출이 도는 사고를 막는다(ADR-0015의 결과 재사용).
 *
 * R10 사전 확인: 주문이 결제 완료가 아니면 WMS를 부르지 않고 지금의 주문 상태를 그대로
 * 돌려준다. Order.markOutboundRequested()의 사후 확인은 "보낸 뒤라 늦다" — 사전 확인을 둔다.
 *
 * 성공 흐름: WMS 호출(접수) → mark(짧은 트랜잭션에서 OUTBOUND_REQUESTED) → OUTBOUND_REQUESTED 반환.
 * 두 자리의 실패를 분리해 잡는다:
 *   (1) WMS 호출 실패 **또는 그 앞의 주문·한정 판매 재로드 실패** — "출고 요청 실패" 로그 + PAID 반환.
 *       재로드도 같은 try에 둔다 — 결제는 이미 커밋됐으므로 재로드 실패가 결제 응답까지 500으로
 *       올라가서는 안 된다(ADR-0016).
 *   (2) 접수 성공 + mark 실패 — "출고 요청은 접수됐지만 주문 상태를 바꾸지 못했다" 로그 +
 *       PAID 반환(Spec 01 받아들인 한계 1: 출고 요청은 갔지만 주문은 PAID).
 * 어느 쪽이든 결제 응답은 200 APPROVED를 그대로 유지한다 — 결제는 이미 커밋됐다.
 */
@Service
public class RequestOutboundService implements RequestOutbound {

    private static final Logger log = LoggerFactory.getLogger(RequestOutboundService.class);

    private final OrderStore orderStore;
    private final LimitedSaleStore limitedSaleStore;
    private final AcceptOutbound acceptOutbound;
    private final MarkOutboundRequestedTransaction markOutboundRequestedTransaction;

    public RequestOutboundService(
            OrderStore orderStore,
            LimitedSaleStore limitedSaleStore,
            AcceptOutbound acceptOutbound,
            MarkOutboundRequestedTransaction markOutboundRequestedTransaction) {
        this.orderStore = orderStore;
        this.limitedSaleStore = limitedSaleStore;
        this.acceptOutbound = acceptOutbound;
        this.markOutboundRequestedTransaction = markOutboundRequestedTransaction;
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public OrderStatus request(Long orderId) {
        try {
            Order order = orderStore.findById(orderId).orElseThrow();
            if (order.getStatus() != OrderStatus.PAID) {
                return order.getStatus();
            }
            LimitedSale sale = limitedSaleStore.findById(order.getLimitedSaleId()).orElseThrow();
            acceptOutbound.accept(orderId, sale.getProduct().getSku(), order.getOrderQuantity());
        } catch (RuntimeException e) {
            log.error("출고 요청 실패: orderId={}", orderId, e);
            return OrderStatus.PAID;
        }

        try {
            markOutboundRequestedTransaction.mark(orderId);
        } catch (RuntimeException e) {
            log.error("출고 요청은 접수됐지만 주문 상태를 바꾸지 못했다: orderId={}", orderId, e);
            return OrderStatus.PAID;
        }

        return OrderStatus.OUTBOUND_REQUESTED;
    }
}
