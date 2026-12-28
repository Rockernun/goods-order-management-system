package com.rockernun.goodsorder.application.outbound;

import com.rockernun.goodsorder.application.order.port.required.OrderStore;
import com.rockernun.goodsorder.domain.order.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 출고 접수 뒤의 주문 상태 변경(R5·R10)을 담당하는 짧은 트랜잭션. Order.markOutboundRequested()가
 * PAID → OUTBOUND_REQUESTED 전이의 사후 확인을 한다. orderStore.flush()는 두지 않는다 —
 * 커밋 시 Hibernate dirty check가 UPDATE를 보낸다. ApplyPaymentTransaction처럼 여기서
 * "다른 테이블 UPDATE 앞 자리"를 짚을 SQL 순서가 없다.
 */
@Component
class MarkOutboundRequestedTransaction {

    private final OrderStore orderStore;

    MarkOutboundRequestedTransaction(OrderStore orderStore) {
        this.orderStore = orderStore;
    }

    @Transactional
    public void mark(Long orderId) {
        Order order = orderStore.findById(orderId).orElseThrow();
        order.markOutboundRequested();
    }
}
