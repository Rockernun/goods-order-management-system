package com.rockernun.goodsorder.application.payment.port.required;

import com.rockernun.goodsorder.application.payment.port.provided.PgApprovalStatus;

/**
 * PG 승인 포트의 응답. APPROVED면 pgTransactionId가 있고, DECLINED면 null이다.
 * 이름은 "~Result" — 저장소의 "~Status"(enum 집합)와 구별된다. 이 record는 상태 하나와
 * 그 상태에 따른 데이터를 함께 담는 구조체다.
 */
public record PaymentApprovalResult(
        PgApprovalStatus status,
        String pgTransactionId
) {
}
