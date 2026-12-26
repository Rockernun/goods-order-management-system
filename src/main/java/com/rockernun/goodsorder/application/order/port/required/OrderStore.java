package com.rockernun.goodsorder.application.order.port.required;

import com.rockernun.goodsorder.domain.order.Order;

import java.util.Optional;

/**
 * Order 저장소의 required 포트(ADR-0020). 어댑터가 구현한다.
 */
public interface OrderStore {

    Order save(Order order);

    Optional<Order> findById(Long id);
}
