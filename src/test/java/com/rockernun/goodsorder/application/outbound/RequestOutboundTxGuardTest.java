package com.rockernun.goodsorder.application.outbound;

import com.rockernun.goodsorder.adapter.persistence.PersistenceAdapterTest;
import com.rockernun.goodsorder.application.outbound.port.provided.RequestOutbound;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * ADR-0016 트랜잭션 가드: 바깥 트랜잭션 안에서 RequestOutbound.request를 부르면 거부한다.
 * NEVER가 없으면 WMS 호출이 바깥 트랜잭션에 합류해, 결제처럼 잠금 유지 상태로 외부 호출이 돌 수 있다
 * (ADR-0015가 결제에서 막은 자리와 같은 사고). 이 테스트가 NEVER를 지웠을 때 red로 짚는다.
 */
class RequestOutboundTxGuardTest extends PersistenceAdapterTest {

    @Autowired RequestOutbound requestOutbound;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;

    @AfterEach
    void cleanup() {
        tx.execute(s -> {
            em.createNativeQuery("DELETE FROM payment_attempt").executeUpdate();
            em.createNativeQuery("DELETE FROM orders").executeUpdate();
            em.createNativeQuery("DELETE FROM buyer_purchase").executeUpdate();
            em.createNativeQuery("UPDATE limited_sale SET pending_quantity = 0, confirmed_quantity = 0 WHERE id = 1").executeUpdate();
            return null;
        });
    }

    @Test
    @DisplayName("ADR-0016 바깥 트랜잭션 안에서 RequestOutbound.request를 호출하면 IllegalTransactionStateException이 터진다")
    void requestRejectsIfCalledInsideTransaction() {
        assertThatThrownBy(() -> tx.execute(status -> requestOutbound.request(999L)))
                .isInstanceOf(IllegalTransactionStateException.class);
    }
}
