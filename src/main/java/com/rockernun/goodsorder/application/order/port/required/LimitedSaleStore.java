package com.rockernun.goodsorder.application.order.port.required;

import com.rockernun.goodsorder.domain.sale.LimitedSale;

import java.util.Optional;

/**
 * LimitedSale 저장소의 required 포트(ADR-0020). 어댑터가 구현한다.
 */
public interface LimitedSaleStore {

    Optional<LimitedSale> findById(Long id);

    /**
     * R1 (ADR-0003): 조건부 UPDATE로 확보 수량을 늘린다. 바뀐 행 수를 반환한다. 0이면 수량 부족.
     */
    int reservePendingQuantity(Long saleId, int quantity);

    /**
     * R8: 결제 반영에서 pending → confirmed로 옮긴다.
     * 바뀐 행 수를 반환한다. 0이면 확보가 부족(비정상, 결제 반영에서 선조건이 어긋남).
     */
    int confirmPayment(Long saleId, int quantity);
}
