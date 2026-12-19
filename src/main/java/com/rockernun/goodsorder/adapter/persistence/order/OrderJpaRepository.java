package com.rockernun.goodsorder.adapter.persistence.order;

import com.rockernun.goodsorder.domain.order.Order;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderJpaRepository extends JpaRepository<Order, Long> {
}
