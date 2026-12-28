package com.rockernun.goodsorder.adapter.pg;

import com.rockernun.goodsorder.application.payment.port.provided.PgApprovalStatus;
import com.rockernun.goodsorder.application.payment.port.required.ApprovePayment;
import com.rockernun.goodsorder.application.payment.port.required.PaymentApprovalResult;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * PG 스텁 어댑터(ADR-0006). 슬라이스 1의 PG는 요청받은 결과를 그대로 낸다 — 승인 또는 거절만.
 * 승인이면 PG 거래 ID를 생성한다.
 */
@Component
class PgStubAdapter implements ApprovePayment {

    @Override
    public PaymentApprovalResult approve(Long paymentAttemptId, long amount, PgApprovalStatus requestedStatus) {
        if (requestedStatus == PgApprovalStatus.APPROVED) {
            return new PaymentApprovalResult(PgApprovalStatus.APPROVED, "PG-" + UUID.randomUUID());
        }
        return new PaymentApprovalResult(PgApprovalStatus.DECLINED, null);
    }
}
