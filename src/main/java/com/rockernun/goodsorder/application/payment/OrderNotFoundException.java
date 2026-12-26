package com.rockernun.goodsorder.application.payment;

/**
 * 결제 요청의 주문이 없거나 요청 구매자의 주문이 아니다(AC-2.2, AC-4.4).
 * 두 자리 모두 같은 예외로 바꾸면 응답(상태·code·메시지·body)이 자동으로 같다 —
 * "주문이 있는지를 다른 구매자에게 알리지 않는다"(Spec 01 AI가 고른 곳 4).
 */
public class OrderNotFoundException extends RuntimeException {
}
