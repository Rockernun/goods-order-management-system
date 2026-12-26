package com.rockernun.goodsorder.application.payment;

import com.rockernun.goodsorder.application.order.port.required.OrderStore;
import com.rockernun.goodsorder.domain.order.Order;
import com.rockernun.goodsorder.domain.order.PaymentAttempt;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import jakarta.persistence.EntityManager;
import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.PessimisticLockException;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * ADR-0015의 1단계 — 짧은 트랜잭션. Order를 다시 로드해 createPaymentAttempt()로
 * REQUESTED 결제 시도를 만든다. Order의 cascade-persist로 payment_attempt INSERT가 나가고,
 * Hibernate dirty check가 orders.version을 올린다. 커밋 시점에 version 충돌
 * (OptimisticLockingFailureException) 또는 1213 데드락(CannotAcquireLockException,
 * payment_attempt FK로 orders에 S 락 + version UPDATE의 X 락 교차)이 섞여 나올 수 있다.
 * 둘의 공통 부모가 ConcurrencyFailureException — 호출자가 잡는다(ADR-0015).
 */
@Component
class RequestPaymentTransaction {

    private final OrderStore orderStore;
    private final EntityManager em;

    RequestPaymentTransaction(OrderStore orderStore, EntityManager em) {
        this.orderStore = orderStore;
        this.em = em;
    }

    @Transactional
    public AttemptCreated createAttempt(Long orderId, BuyerId buyerId) {
        Order order = orderStore.findById(orderId)
                .filter(o -> o.getBuyerId().equals(buyerId))
                .orElseThrow(OrderNotFoundException::new);

        // R6·R7: Order.createPaymentAttempt()가 다시 체크. 바깥에서 PENDING_PAYMENT를 확인한
        // 시점과 이 자리의 상태가 달라졌을 수 있어 경계에서 한 번 더 짚는다.
        PaymentAttempt attempt = order.createPaymentAttempt();

        // Order는 findById로 로드돼 managed 상태. cascade-persist가 flush 시점에 자식
        // PaymentAttempt를 persist한다. 명시 flush로 IDENTITY INSERT를 커밋 전에 보내
        // attempt.getId()를 세팅받는다 — 커밋 직전에 return 값을 평가하기 때문.
        //
        // em.flush()는 @Repository가 아닌 @Component bean의 호출이라 Spring의
        // PersistenceExceptionTranslator가 자동으로 걸리지 않는다. flush 중 터지는 JPA 예외를
        // 수동으로 Spring DAO의 ConcurrencyFailureException 계열로 바꿔, 호출자가 catch 범위 하나로 처리하게 한다.
        try {
            em.flush();
        } catch (OptimisticLockException e) {
            throw new OptimisticLockingFailureException("version 충돌 (payment_attempt + orders.version UPDATE)", e);
        } catch (PessimisticLockException e) {
            throw new CannotAcquireLockException("1213 데드락 (payment_attempt INSERT의 orders FK S 락 + version UPDATE X 락)", e);
        }

        return new AttemptCreated(attempt.getId(), attempt.getPaymentAmount());
    }
}
