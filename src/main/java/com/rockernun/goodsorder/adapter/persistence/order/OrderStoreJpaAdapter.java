package com.rockernun.goodsorder.adapter.persistence.order;

import com.rockernun.goodsorder.application.order.port.required.OrderStore;
import com.rockernun.goodsorder.domain.order.Order;
import org.springframework.stereotype.Component;

@Component
class OrderStoreJpaAdapter implements OrderStore {

    private final OrderJpaRepository jpa;

    OrderStoreJpaAdapter(OrderJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public Order save(Order order) {
        return jpa.save(order);
    }
}
