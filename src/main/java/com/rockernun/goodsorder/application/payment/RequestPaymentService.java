package com.rockernun.goodsorder.application.payment;

import com.rockernun.goodsorder.application.payment.port.provided.PaymentRequested;
import com.rockernun.goodsorder.application.payment.port.provided.PgApprovalStatus;
import com.rockernun.goodsorder.application.payment.port.provided.RequestPayment;
import com.rockernun.goodsorder.application.payment.port.required.ApprovePayment;
import com.rockernun.goodsorder.application.payment.port.required.PaymentApprovalResult;
import com.rockernun.goodsorder.domain.order.OrderStatus;
import com.rockernun.goodsorder.domain.order.PaymentInProgressException;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 결제하기 유스케이스 구현(ADR-0020 네이밍 관습).
 * ADR-0015의 세 단계:
 * 1. 짧은 트랜잭션: 결제 시도를 REQUESTED로 만들고 orders.version을 올려 커밋.
 *    ConcurrencyFailureException → PG 부르지 않고 PAYMENT_IN_PROGRESS로 거부.
 * 2. 트랜잭션 밖: PG 포트 호출.
 * 3. 짧은 트랜잭션(R17): 승인이면 결제 시도 APPROVED + 주문 PAID + pending→confirmed 이동.
 *    거절이면 결제 시도 DECLINED, 주문은 PENDING_PAYMENT 그대로.
 * 최상위 메서드는 {@code @Transactional(NEVER)} — 바깥 트랜잭션에서 호출되면 PG 호출이
 * 트랜잭션 안으로 들어가는 사고(ADR-0015가 막은 자리)가 조용히 돌아오는 경로를 차단한다.
 * 주문 조회·상태 확인은 1단계의 Order.createPaymentAttempt() 안에서 이루어진다 —
 * R6·R7의 "지키는 곳"이 도메인 하나로 모인다.
 */
@Service
public class RequestPaymentService implements RequestPayment {

    private final RequestPaymentTransaction requestPaymentTransaction;
    private final ApprovePayment approvePayment;
    private final ApplyPaymentTransaction applyPaymentTransaction;

    public RequestPaymentService(
            RequestPaymentTransaction requestPaymentTransaction,
            ApprovePayment approvePayment,
            ApplyPaymentTransaction applyPaymentTransaction) {
        this.requestPaymentTransaction = requestPaymentTransaction;
        this.approvePayment = approvePayment;
        this.applyPaymentTransaction = applyPaymentTransaction;
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public PaymentRequested request(BuyerId buyerId, Long orderId, PgApprovalStatus pgApprovalStatus) {
        // 1단계. ConcurrencyFailureException(version 충돌·1213·1205의 공통 부모)은
        // orderStore.flush()의 Spring Data 프록시가 변환해 올린다(ADR-0015).
        AttemptCreated attempt;
        try {
            attempt = requestPaymentTransaction.createAttempt(orderId, buyerId);
        } catch (ConcurrencyFailureException e) {
            throw new PaymentInProgressException();
        }

        // 2단계. 트랜잭션 밖 — 주문 행에 DB 잠금이 없다.
        PaymentApprovalResult result = approvePayment.approve(
                attempt.paymentAttemptId(), attempt.amount(), pgApprovalStatus);

        // 3단계.
        OrderStatus finalStatus = applyPaymentTransaction.apply(orderId, result);

        return new PaymentRequested(attempt.paymentAttemptId(), result.status(), finalStatus);
    }
}
