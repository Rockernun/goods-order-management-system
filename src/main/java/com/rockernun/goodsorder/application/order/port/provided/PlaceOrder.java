package com.rockernun.goodsorder.application.order.port.provided;

import com.rockernun.goodsorder.domain.shared.BuyerId;

/**
 * 주문하기 유스케이스의 provided 포트(ADR-0020).
 * HTTP 컨트롤러 같은 외부 액터가 이 인터페이스를 호출해 애플리케이션에 "주문 배치"를 요청한다.
 */
public interface PlaceOrder {

    OrderPlaced place(BuyerId buyerId, int orderQuantity);
}
