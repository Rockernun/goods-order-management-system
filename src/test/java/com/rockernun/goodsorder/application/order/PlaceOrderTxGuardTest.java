package com.rockernun.goodsorder.application.order;

import com.rockernun.goodsorder.adapter.persistence.PersistenceAdapterTest;
import com.rockernun.goodsorder.application.order.port.provided.PlaceOrder;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * ADR-0021의 트랜잭션 가드. PlaceOrder.place가 바깥 트랜잭션 안에서 호출되면
 * ensureExists가 그 트랜잭션에 합류해 "품절 뒤 같은 구매자 동시 주문"의 데드락이
 * 조용히 돌아온다. @Transactional(propagation = NEVER)로 그 호출을
 * IllegalTransactionStateException으로 바로 드러낸다.
 */
class PlaceOrderTxGuardTest extends PersistenceAdapterTest {

    @Autowired PlaceOrder placeOrder;
    @Autowired TransactionTemplate tx;

    @Test
    @DisplayName("ADR-0021 바깥 트랜잭션 안에서 place를 호출하면 IllegalTransactionStateException이 터진다")
    void placeRejectsIfCalledInsideTransaction() {
        assertThatThrownBy(() -> tx.execute(status -> {
            placeOrder.place(new BuyerId("buyer-tx-guard"), 1);

            return null;
        })).isInstanceOf(IllegalTransactionStateException.class);
    }
}
