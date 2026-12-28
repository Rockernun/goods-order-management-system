package com.rockernun.goodsorder.application.payment;

/**
 * 1단계(RequestPaymentTransaction) 결과. PG 호출에 넘길 결제 시도의 id와 금액.
 */
record AttemptCreated(Long paymentAttemptId, long amount) {
}
