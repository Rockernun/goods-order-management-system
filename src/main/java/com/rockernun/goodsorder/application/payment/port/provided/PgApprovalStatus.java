package com.rockernun.goodsorder.application.payment.port.provided;

/**
 * 결제하기 요청에서 "PG 스텁이 낼 결과"를 고르는 입력(Spec 01 AI가 고른 곳 13).
 * 슬라이스 1의 PG 스텁은 TIMEOUT을 내지 않으므로 두 값뿐이다.
 */
public enum PgApprovalStatus {
    APPROVED,
    DECLINED
}
