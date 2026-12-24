package com.rockernun.goodsorder.adapter.persistence.purchase;

import com.rockernun.goodsorder.application.order.port.required.BuyerPurchaseStore;
import com.rockernun.goodsorder.domain.purchase.BuyerPurchase;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import org.springframework.stereotype.Component;

@Component
class BuyerPurchaseStoreJpaAdapter implements BuyerPurchaseStore {

    private final BuyerPurchaseJpaRepository jpa;

    BuyerPurchaseStoreJpaAdapter(BuyerPurchaseJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public BuyerPurchase findOrCreate(Long limitedSaleId, BuyerId buyerId) {
        // 한 트랜잭션 안에서 "SELECT → 없으면 INSERT" 하면 유니크 충돌이 전체 롤백을 유발한다.
        // INSERT IGNORE로 조용히 지나간 뒤 SELECT로 행을 가져온다(ADR-0013).
        jpa.insertIfAbsent(limitedSaleId, buyerId.getValue());

        return jpa.findByLimitedSaleIdAndBuyerId(limitedSaleId, buyerId)
                .orElseThrow(() -> new IllegalStateException(
                        "BuyerPurchase insertIfAbsent 뒤에도 행을 못 찾는다: sale=" + limitedSaleId
                                + " buyer=" + buyerId.getValue()));
    }

    @Override
    public int reservePendingQuantity(Long buyerPurchaseId, int quantity, int purchaseLimit) {
        return jpa.reservePendingQuantity(buyerPurchaseId, quantity, purchaseLimit);
    }
}
