package com.rockernun.goodsorder.adapter.persistence.purchase;

import com.rockernun.goodsorder.application.order.port.required.BuyerPurchaseStore;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class BuyerPurchaseStoreJpaAdapter implements BuyerPurchaseStore {

    private final BuyerPurchaseJpaRepository jpa;

    BuyerPurchaseStoreJpaAdapter(BuyerPurchaseJpaRepository jpa) {
        this.jpa = jpa;
    }

    /**
     * 짧은 자기 트랜잭션. 주문 트랜잭션 밖에서 호출된다(ADR-0021).
     * ensureRowExists의 INSERT가 유니크 충돌에 shared lock을 걸더라도 이 트랜잭션이 즉시
     * 커밋되어 lock이 풀린다 — 뒤의 주문 트랜잭션에는 S lock이 쥐어지지 않는다.
     */
    @Override
    @Transactional
    public void ensureExists(Long limitedSaleId, BuyerId buyerId) {
        jpa.ensureRowExists(limitedSaleId, buyerId.getValue());
    }

    /**
     * 주문 트랜잭션 안에서 호출된다. 자기 @Transactional은 없다 — 호출자의 트랜잭션에 참여한다.
     */
    @Override
    public int reservePendingQuantity(Long limitedSaleId, BuyerId buyerId, int quantity, int purchaseLimit) {
        return jpa.reservePendingQuantity(limitedSaleId, buyerId, quantity, purchaseLimit);
    }
}
