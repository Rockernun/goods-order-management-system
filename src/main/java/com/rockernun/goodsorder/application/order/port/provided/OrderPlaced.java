package com.rockernun.goodsorder.application.order.port.provided;

import com.rockernun.goodsorder.domain.order.OrderStatus;

/**
 * 주문 배치 결과. PlaceOrder.place의 반환값.
 */
public record OrderPlaced(Long orderId, OrderStatus status) {
}
