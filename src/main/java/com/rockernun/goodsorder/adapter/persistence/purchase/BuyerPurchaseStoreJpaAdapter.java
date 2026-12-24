package com.rockernun.goodsorder.adapter.persistence.purchase;

import com.rockernun.goodsorder.application.order.port.required.BuyerPurchaseStore;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import org.springframework.stereotype.Component;

@Component
class BuyerPurchaseStoreJpaAdapter implements BuyerPurchaseStore {

    private final BuyerPurchaseJpaRepository jpa;

    BuyerPurchaseStoreJpaAdapter(BuyerPurchaseJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public int reservePendingQuantity(Long limitedSaleId, BuyerId buyerId, int quantity, int purchaseLimit) {
        return jpa.reservePendingQuantity(limitedSaleId, buyerId.getValue(), quantity, purchaseLimit);
    }
}
