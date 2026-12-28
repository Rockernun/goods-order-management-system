package com.rockernun.goodsorder.application.payment;

import com.rockernun.goodsorder.application.order.port.required.OrderStore;
import com.rockernun.goodsorder.domain.order.Order;
import com.rockernun.goodsorder.domain.order.PaymentAttempt;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * ADR-0015의 1단계 — 짧은 트랜잭션. Order를 다시 로드해 createPaymentAttempt()로
 * REQUESTED 결제 시도를 만든다. Order의 cascade-persist로 payment_attempt INSERT가 나가고,
 * Hibernate dirty check가 orders.version을 올린다. flush 시점에 version 충돌
 * (OptimisticLockingFailureException), 1213 데드락, 1205 타임아웃 셋이 나올 수 있다.
 * 1213은 두 결제가 payment_attempt FK로 orders 행에 S 락을 함께 건 채, 서로 version
 * UPDATE의 X 락을 기다려서 난다. 1205는 orders 행의 락을 innodb_lock_wait_timeout
 * (기본 50초)보다 오래 기다려서 난다. 1213과 1205는 Spring DAO가 둘 다
 * CannotAcquireLockException으로 번역한다. 셋의 공통 부모가 ConcurrencyFailureException이고,
 * orderStore.flush()의 Spring Data 리포지토리 프록시가 JPA 예외를 Spring DAO로
 * **자동 변환**한다. 호출자가 ConcurrencyFailureException 하나로 잡아 PAYMENT_IN_PROGRESS로
 * 거부한다(ADR-0015).
 */
@Component
class RequestPaymentTransaction {

    private final OrderStore orderStore;

    RequestPaymentTransaction(OrderStore orderStore) {
        this.orderStore = orderStore;
    }

    @Transactional
    public AttemptCreated createAttempt(Long orderId, BuyerId buyerId) {
        Order order = orderStore.findById(orderId)
                .filter(o -> o.getBuyerId().equals(buyerId))
                .orElseThrow(OrderNotFoundException::new);

        // R6·R7: Order.createPaymentAttempt()가 체크 — 결제 대기 상태 + 진행 중 결제 시도 없음.
        PaymentAttempt attempt = order.createPaymentAttempt();

        // Order는 findById로 로드돼 managed. cascade-persist가 flush 시점에 자식 PaymentAttempt를
        // persist한다. flush를 명시 호출해 IDENTITY INSERT를 커밋 전에 보내 attempt.getId()를
        // 세팅받는다. 이 자리에서 터지는 JPA 예외는 Spring Data 프록시가 ConcurrencyFailureException
        // 계열로 변환해 호출자에 올려 보낸다 — 수동 변환은 두지 않는다.
        orderStore.flush();

        return new AttemptCreated(attempt.getId(), attempt.getPaymentAmount());
    }
}
