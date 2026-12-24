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
     * R2의 원자적 UPSERT. "(한정 판매, 구매자) 행이 없으면 pending=qty로 만들고,
     * 있으면 (pending + confirmed + qty <= purchaseLimit)일 때만 pending을 qty만큼 올린다."
     * <ul>
     *   <li>INSERT 성공: affected rows = 1</li>
     *   <li>UPDATE가 조건 참으로 값을 바꿈: affected rows = 2</li>
     *   <li>UPDATE가 조건 거짓으로 값이 그대로: affected rows = 0 (한도 초과)</li>
     * </ul>
     * 숫자 의미는 MySQL Connector/J의 {@code useAffectedRows=false}(기본값)에 의존한다.
     */
    @Modifying
    @Query(value = "INSERT INTO buyer_purchase (limited_sale_id, buyer_id, pending_quantity, confirmed_quantity) " +
                   "VALUES (:saleId, :buyerId, :qty, 0) " +
                   "ON DUPLICATE KEY UPDATE pending_quantity = " +
                   "IF(pending_quantity + confirmed_quantity + :qty <= :purchaseLimit, " +
                   "   pending_quantity + :qty, " +
                   "   pending_quantity)",
           nativeQuery = true)
    int reservePendingQuantity(@Param("saleId") Long saleId,
                               @Param("buyerId") String buyerId,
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
