package com.rockernun.goodsorder.application.payment;

import com.rockernun.goodsorder.application.order.port.required.OrderStore;
import com.rockernun.goodsorder.application.payment.port.provided.PaymentRequested;
import com.rockernun.goodsorder.application.payment.port.provided.PgApprovalStatus;
import com.rockernun.goodsorder.application.payment.port.provided.RequestPayment;
import com.rockernun.goodsorder.domain.order.Order;
import com.rockernun.goodsorder.domain.order.OrderNotPendingPaymentException;
import com.rockernun.goodsorder.domain.order.OrderStatus;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 결제하기 유스케이스 구현(ADR-0020 네이밍 관습).
 * ADR-0015의 세 단계:
 * 1. 짧은 트랜잭션: 결제 시도를 REQUESTED로 만들고 주문 version을 올려 커밋.
 *    ConcurrencyFailureException → PG 부르지 않고 PAYMENT_IN_PROGRESS로 거부.
 * 2. 트랜잭션 밖: PG 포트 호출.
 * 3. 짧은 트랜잭션(R17): 승인이면 결제 시도 APPROVED + 주문 PAID + pending→confirmed 이동.
 *    거절이면 결제 시도 DECLINED, 주문은 PENDING_PAYMENT 그대로.
 * 최상위 메서드는 {@code @Transactional(NEVER)} — 바깥 트랜잭션에서 호출되면 PG 호출이
 * 트랜잭션 안으로 들어가는 사고(ADR-0015가 막은 자리)가 조용히 돌아오는 경로를 차단한다.
 */
@Service
public class RequestPaymentService implements RequestPayment {

    private final OrderStore orderStore;

    public RequestPaymentService(OrderStore orderStore) {
        this.orderStore = orderStore;
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public PaymentRequested request(BuyerId buyerId, Long orderId, PgApprovalStatus pgApprovalStatus) {
        Order order = orderStore.findById(orderId)
                .filter(o -> o.getBuyerId().equals(buyerId))
                .orElseThrow(OrderNotFoundException::new);

        if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            throw new OrderNotPendingPaymentException();
        }

        throw new UnsupportedOperationException("작업 6의 AC-2.* 성공 경로에서 채운다.");
    }
}
