package com.rockernun.goodsorder.application.order.port.required;

import com.rockernun.goodsorder.domain.shared.BuyerId;

/**
 * BuyerPurchase 저장소의 required 포트(ADR-0020). 어댑터가 구현한다.
 */
public interface BuyerPurchaseStore {

    /**
     * R2: "(한정 판매, 구매자) 행이 없으면 만들고, 있으면 (확보 + 확정 + 수량)이 구매 한도 이하일 때만 확보 수량을 늘린다"의
     * 원자적 UPSERT. 유니크 충돌과 한도 초과를 한 네이티브 쿼리로 다룬다.
     * 바뀐 행 수를 반환한다. 0이면 한도 초과(이미 있는 행에 UPDATE가 조건으로 막혔다).
     */
    int reservePendingQuantity(Long limitedSaleId, BuyerId buyerId, int quantity, int purchaseLimit);
}
