package com.rockernun.goodsorder.application.payment;

import com.rockernun.goodsorder.application.outbound.port.provided.RequestOutbound;
import com.rockernun.goodsorder.application.payment.port.provided.PaymentRequested;
import com.rockernun.goodsorder.application.payment.port.provided.PgApprovalStatus;
import com.rockernun.goodsorder.application.payment.port.provided.RequestPayment;
import com.rockernun.goodsorder.application.payment.port.required.ApprovePayment;
import com.rockernun.goodsorder.application.payment.port.required.PaymentApprovalResult;
import com.rockernun.goodsorder.domain.order.OrderStatus;
import com.rockernun.goodsorder.domain.order.PaymentInProgressException;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
 * R6의 "지키는 곳"이 도메인 하나로 모인다(R7은 createPaymentAttempt()의 확인과 주문의 version이
 * 함께 지킨다 — Domain 01 R7).
 * 3단계 실패 로그는 이 자리에서 남긴다. ApplyPaymentTransaction 안에서는 Order.applyPaymentApproval()
 * 이 메모리 상태를 APPROVED로 바꿔 둔 뒤라 "REQUESTED 결제 시도"를 찾아 id를 얻을 수 없다.
 * 1단계가 돌려준 attempt.paymentAttemptId()는 그 자리에서도 정확한 값으로 남아 있다.
 */
@Service
public class RequestPaymentService implements RequestPayment {

    private static final Logger log = LoggerFactory.getLogger(RequestPaymentService.class);

    private final RequestPaymentTransaction requestPaymentTransaction;
    private final ApprovePayment approvePayment;
    private final ApplyPaymentTransaction applyPaymentTransaction;
    private final RequestOutbound requestOutbound;

    public RequestPaymentService(
            RequestPaymentTransaction requestPaymentTransaction,
            ApprovePayment approvePayment,
            ApplyPaymentTransaction applyPaymentTransaction,
            RequestOutbound requestOutbound) {
        this.requestPaymentTransaction = requestPaymentTransaction;
        this.approvePayment = approvePayment;
        this.applyPaymentTransaction = applyPaymentTransaction;
        this.requestOutbound = requestOutbound;
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public PaymentRequested request(BuyerId buyerId, Long orderId, PgApprovalStatus pgApprovalStatus) {
        AttemptCreated attempt;
        try {
            attempt = requestPaymentTransaction.createAttempt(orderId, buyerId);
        } catch (ConcurrencyFailureException e) {
            throw new PaymentInProgressException();
        }

        PaymentApprovalResult result = approvePayment.approve(
                attempt.paymentAttemptId(), attempt.amount(), pgApprovalStatus);

        OrderStatus finalStatus;
        try {
            finalStatus = applyPaymentTransaction.apply(orderId, result);
        } catch (RuntimeException e) {
            log.error("결제 반영 실패: orderId={} paymentAttemptId={} pgTransactionId={}",
                    orderId, attempt.paymentAttemptId(), result.pgTransactionId(), e);
            throw e;
        }

        // 결제 반영이 PAID로 끝나면 출고 요청까지 흘려 보낸다(ADR-0016). 호출은 결제 반영 try 밖에서
        // 한다 — 안에 두면 출고 쪽 예외가 "결제 반영 실패" 로그로 잘못 찍힌다. RequestOutboundService가
        // 주문을 다시 읽지 못한 경우를 포함해 출고 흐름의 RuntimeException을 두 catch(WMS 자리, mark 자리)로
        // 잡아 PAID 반환 + 로그로 바꾸므로, 결제는 이미 커밋된 상태에서 응답이 500으로 올라가지 않는다.
        if (finalStatus == OrderStatus.PAID) {
            finalStatus = requestOutbound.request(orderId);
        }

        return new PaymentRequested(attempt.paymentAttemptId(), result.status(), finalStatus);
    }
}
