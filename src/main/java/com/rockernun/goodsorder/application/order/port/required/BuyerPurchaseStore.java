package com.rockernun.goodsorder.application.order.port.required;

import com.rockernun.goodsorder.domain.shared.BuyerId;

/**
 * BuyerPurchase 저장소의 required 포트(ADR-0020).
 * <p>
 * R2의 두 결정(행 생성, 조건부 UPDATE)을 두 메서드로 나눈다. ensureExists는 "짧은 자기
 * 트랜잭션"에서 행만 만들고 커밋한다. reservePendingQuantity는 주문 트랜잭션 안에서
 * "조건부 UPDATE"로 확보 수량을 늘린다. 두 트랜잭션을 차례로 호출하면 품절 뒤 같은
 * 구매자가 동시에 주문해도 1213 데드락 체인이 성립하지 않는다(ADR-0021).
 */
public interface BuyerPurchaseStore {

    /**
     * (한정 판매, 구매자) 행이 없으면 만든다. 짧은 자기 트랜잭션으로 커밋한다.
     * 이미 있으면 아무 변화도 없다.
     */
    void ensureExists(Long limitedSaleId, BuyerId buyerId);

    /**
     * R2: (확보 + 확정 + 수량)이 구매 한도 이하일 때만 확보 수량을 늘린다.
     * 바뀐 행 수를 반환한다. 0이면 한도 초과.
     * 주문 트랜잭션 안에서 호출한다 — ensureExists가 먼저 돌아 행이 이미 있다.
     */
    int reservePendingQuantity(Long limitedSaleId, BuyerId buyerId, int quantity, int purchaseLimit);

    /**
     * R8: 결제 반영에서 pending → confirmed로 옮긴다.
     * 바뀐 행 수를 반환한다. 0이면 확보가 부족(비정상, 결제 반영에서 선조건이 어긋남).
     */
    int confirmPayment(Long limitedSaleId, BuyerId buyerId, int quantity);
}
