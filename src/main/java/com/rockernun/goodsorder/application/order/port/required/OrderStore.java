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
     * 영속성 컨텍스트의 밀린 변경(UPDATE·INSERT)을 DB로 보낸다.
     * ADR-0014의 결제 반영 트랜잭션에서 Order·PaymentAttempt의 상태 변경을 "지금" 보내야
     * 뒤의 LimitedSale UPDATE가 실패할 때 함께 롤백된다. save(managed entity)는 SQL을
     * 보내지 않으므로 이 자리에 flush()를 쓴다.
     */
    void flush();
}
