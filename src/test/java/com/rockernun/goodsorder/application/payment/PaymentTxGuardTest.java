package com.rockernun.goodsorder.application.payment;

import com.rockernun.goodsorder.adapter.persistence.PersistenceAdapterTest;
import com.rockernun.goodsorder.application.payment.port.provided.PgApprovalStatus;
import com.rockernun.goodsorder.application.payment.port.provided.RequestPayment;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * ADR-0015의 트랜잭션 가드. RequestPayment.request가 바깥 트랜잭션 안에서 호출되면
 * 1단계가 거기에 합류해, 커밋되지 않은 채 PG를 부르게 된다. 그러면 3단계가 실패할 때
 * 결제 시도 기록까지 사라져 이중 결제가 가능해지고, PG가 응답할 때까지 주문 행의 락과
 * 커넥션을 쥔다. @Transactional(propagation = NEVER)가 그 호출을
 * IllegalTransactionStateException으로 바로 드러낸다.
 */
class PaymentTxGuardTest extends PersistenceAdapterTest {

    @Autowired RequestPayment requestPayment;
    @Autowired TransactionTemplate tx;

    @Test
    @DisplayName("ADR-0015 바깥 트랜잭션 안에서 request를 호출하면 IllegalTransactionStateException이 터진다")
    void requestRejectsIfCalledInsideTransaction() {
        assertThatThrownBy(() -> tx.execute(status -> {
            requestPayment.request(new BuyerId("buyer-tx-guard"), 999L, PgApprovalStatus.APPROVED);

            return null;
        })).isInstanceOf(IllegalTransactionStateException.class);
    }
}
