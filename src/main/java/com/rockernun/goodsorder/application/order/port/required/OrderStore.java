package com.rockernun.goodsorder.application.order.port.required;

import com.rockernun.goodsorder.domain.order.Order;

import java.util.Optional;

/**
 * Order 저장소의 required 포트(ADR-0020). 어댑터가 구현한다.
 */
public interface OrderStore {

    Order save(Order order);

    Optional<Order> findById(Long id);

    /**
     * 영속성 컨텍스트의 밀린 변경을 지금 DB로 보낸다. save(managed entity)는 SQL을 안 보내므로
     * 두 자리에서 쓴다 — 결제 반영의 Order·PaymentAttempt UPDATE를 한정 판매 UPDATE보다 먼저
     * 보낼 때(ADR-0014의 순서), 그리고 1단계에서 결제 시도 ID를 받을 때(ADR-0015의 1단계는
     * 결제 시도 ID를 바깥에 넘긴다).
     */
    void flush();
}
