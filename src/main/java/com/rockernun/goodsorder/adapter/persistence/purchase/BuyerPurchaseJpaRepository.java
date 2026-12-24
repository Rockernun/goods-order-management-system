package com.rockernun.goodsorder.adapter.persistence.purchase;

import com.rockernun.goodsorder.domain.purchase.BuyerPurchase;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface BuyerPurchaseJpaRepository extends JpaRepository<BuyerPurchase, Long> {

    Optional<BuyerPurchase> findByLimitedSaleIdAndBuyerId(Long limitedSaleId, BuyerId buyerId);

    /**
     * BP 행이 없으면 pending=0, confirmed=0으로 만든다. 있으면 id=id로 noop.
     * ADR-0013의 유니크 제약이 동시 생성을 하나로 좁히고, INSERT 충돌은 ON DUPLICATE KEY UPDATE로
     * 삼키므로 유니크 예외가 트랜잭션을 롤백-only로 표시하지 않는다.
     */
    @Modifying
    @Query(value = "INSERT INTO buyer_purchase (limited_sale_id, buyer_id, pending_quantity, confirmed_quantity) " +
                   "VALUES (:saleId, :buyerId, 0, 0) " +
                   "ON DUPLICATE KEY UPDATE id = id",
           nativeQuery = true)
    int ensureRowExists(@Param("saleId") Long saleId, @Param("buyerId") String buyerId);

    /**
     * R2 조건부 UPDATE. (pending + confirmed + :qty)가 :purchaseLimit 이하일 때만 pending을 올린다.
     * 바뀐 행 수를 반환한다. 0이면 한도 초과(WHERE가 걸러서 UPDATE가 실행되지 않은 것).
     * useAffectedRows 설정과 무관하다 — "조건이 거짓이어서 unchanged UPDATE"가 아니라
     * "WHERE가 거짓이어서 UPDATE 자체가 돌지 않은 것"이므로 숫자는 명확히 0이다.
     */
    @Modifying
    @Query("UPDATE BuyerPurchase bp SET bp.pendingQuantity = bp.pendingQuantity + :qty " +
           "WHERE bp.limitedSaleId = :saleId AND bp.buyerId = :buyerId " +
           "AND bp.pendingQuantity + bp.confirmedQuantity + :qty <= :purchaseLimit")
    int reservePendingQuantity(@Param("saleId") Long saleId,
                               @Param("buyerId") BuyerId buyerId,
                               @Param("qty") int qty,
                               @Param("purchaseLimit") int purchaseLimit);

    /**
     * R8 (ADR-0015): 승인 뒤 확보 수량을 판매 확정 수량으로 옮긴다.
     * 확보 수량이 주문 수량 이상일 때만 바꾼다. 바뀐 행 0은 "확보가 없다"는 뜻.
     */
    @Modifying
    @Query("UPDATE BuyerPurchase bp SET bp.pendingQuantity = bp.pendingQuantity - :qty, " +
           "bp.confirmedQuantity = bp.confirmedQuantity + :qty " +
           "WHERE bp.id = :id AND bp.pendingQuantity >= :qty")
    int confirmPayment(@Param("id") Long id, @Param("qty") int qty);
}
