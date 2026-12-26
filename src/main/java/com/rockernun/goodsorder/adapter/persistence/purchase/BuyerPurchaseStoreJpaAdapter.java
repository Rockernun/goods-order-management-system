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
     * ensureRowExists의 INSERT가 잡는 X 락(MySQL 8.4 17.7.3):
     * 중복이면 유니크 인덱스에 X next-key 락, 새 행이면 그 행의 X 레코드 락.
     * 이 트랜잭션이 즉시 커밋되어 lock이 풀린다 — 뒤의 주문 트랜잭션은 BP 행에
     * INSERT가 아니라 조건부 UPDATE로 접근하므로 lock 영역이 그 레코드 하나로 좁혀진다.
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

    /**
     * 결제 반영 트랜잭션 안에서 호출된다. (sale_id, buyer_id)로 bp를 찾아 confirmPayment(bpId, qty)
     * 조건부 UPDATE를 돌린다.
     */
    @Override
    public int confirmPayment(Long limitedSaleId, BuyerId buyerId, int quantity) {
        return jpa.findByLimitedSaleIdAndBuyerId(limitedSaleId, buyerId)
                .map(bp -> jpa.confirmPayment(bp.getId(), quantity))
                .orElse(0);
    }
}
