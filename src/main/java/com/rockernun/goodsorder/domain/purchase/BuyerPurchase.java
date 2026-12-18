package com.rockernun.goodsorder.domain.purchase;

import com.rockernun.goodsorder.domain.shared.BuyerId;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BuyerPurchase {

    private Long id;
    private Long version;
    private Long limitedSaleId;
    private BuyerId buyerId;
    private int pendingQuantity;
    private int confirmedQuantity;

    public BuyerPurchase(Long limitedSaleId, BuyerId buyerId) {
        this.limitedSaleId = limitedSaleId;
        this.buyerId = buyerId;
        this.pendingQuantity = 0;
        this.confirmedQuantity = 0;
    }

    public void reserve(int quantity) {
        this.pendingQuantity += quantity;
    }

    public void confirmPayment(int quantity) {
        this.pendingQuantity -= quantity;
        this.confirmedQuantity += quantity;
    }
}
