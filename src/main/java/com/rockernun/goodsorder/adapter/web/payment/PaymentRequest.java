package com.rockernun.goodsorder.adapter.web.payment;

import com.rockernun.goodsorder.application.payment.port.provided.PgApprovalStatus;

/**
 * 결제하기 요청 바디. pgApprovalStatus는 필수 — null이나 누락이면 400으로 거부해
 * "null 암묵 → DECLINED 결제 시도"로 가는 실수를 막는다.
 */
public record PaymentRequest(PgApprovalStatus pgApprovalStatus) {

    public PaymentRequest {
        if (pgApprovalStatus == null) {
            throw new IllegalArgumentException("pgApprovalStatus는 필수다.");
        }
    }
}
