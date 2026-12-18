package com.rockernun.goodsorder.domain.sale;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Clock;
import java.time.Instant;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LimitedSale {

    private Long id;
    private Long version;
    private Product product;
    private long salePrice;
    private Instant saleStartAt;
    private int allocatedQuantity;
    private int pendingQuantity;
    private int confirmedQuantity;
    private int purchaseLimit;

    public LimitedSale(Product product, long salePrice, Instant saleStartAt, int allocatedQuantity, int purchaseLimit) {
        this.product = product;
        this.salePrice = salePrice;
        this.saleStartAt = saleStartAt;
        this.allocatedQuantity = allocatedQuantity;
        this.pendingQuantity = 0;
        this.confirmedQuantity = 0;
        this.purchaseLimit = purchaseLimit;
    }

    public void verifyStarted(Clock clock) {
        if (clock.instant().isBefore(saleStartAt)) {
            throw new SaleNotStartedException();
        }
    }

    public int remainingQuantity() {
        return allocatedQuantity - pendingQuantity - confirmedQuantity;
    }

    public void reserve(int quantity) {
        this.pendingQuantity += quantity;
    }

    public void confirmPayment(int quantity) {
        this.pendingQuantity -= quantity;
        this.confirmedQuantity += quantity;
    }
}
