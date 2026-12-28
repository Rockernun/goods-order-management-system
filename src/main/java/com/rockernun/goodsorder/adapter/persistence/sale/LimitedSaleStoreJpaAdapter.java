package com.rockernun.goodsorder.adapter.persistence.sale;

import com.rockernun.goodsorder.application.order.port.required.LimitedSaleStore;
import com.rockernun.goodsorder.domain.sale.LimitedSale;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
class LimitedSaleStoreJpaAdapter implements LimitedSaleStore {

    private final LimitedSaleJpaRepository jpa;

    LimitedSaleStoreJpaAdapter(LimitedSaleJpaRepository jpa) {
        this.jpa = jpa;
    }

    @Override
    public Optional<LimitedSale> findById(Long id) {
        return jpa.findById(id);
    }

    @Override
    public int reservePendingQuantity(Long saleId, int quantity) {
        return jpa.reservePendingQuantity(saleId, quantity);
    }

    @Override
    public int confirmPayment(Long saleId, int quantity) {
        return jpa.confirmPayment(saleId, quantity);
    }
}
