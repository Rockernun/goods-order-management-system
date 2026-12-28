package com.rockernun.goodsorder.application.outbound;

import com.rockernun.goodsorder.application.order.port.required.OrderStore;
import com.rockernun.goodsorder.application.outbound.port.provided.RequestOutbound;
import com.rockernun.goodsorder.domain.order.Order;
import com.rockernun.goodsorder.domain.order.OrderStatus;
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
 * 다음 커밋에서 WMS 호출과 접수 뒤 상태 변경 자리를 채운다.
 */
@Service
public class RequestOutboundService implements RequestOutbound {

    private final OrderStore orderStore;

    public RequestOutboundService(OrderStore orderStore) {
        this.orderStore = orderStore;
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public OrderStatus request(Long orderId) {
        Order order = orderStore.findById(orderId).orElseThrow();
        if (order.getStatus() != OrderStatus.PAID) {
            return order.getStatus();
        }
        return order.getStatus();
    }
}
