package com.rockernun.goodsorder.adapter.persistence.purchase;

import com.rockernun.goodsorder.adapter.persistence.PersistenceAdapterTest;
import com.rockernun.goodsorder.adapter.persistence.sale.LimitedSaleJpaRepository;
import com.rockernun.goodsorder.domain.purchase.BuyerPurchase;
import com.rockernun.goodsorder.domain.sale.LimitedSale;
import com.rockernun.goodsorder.domain.sale.Product;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Transactional
class BuyerPurchaseJpaRepositoryTest extends PersistenceAdapterTest {

    @Autowired
    BuyerPurchaseJpaRepository repository;

    @Autowired
    LimitedSaleJpaRepository saleRepository;

    @Autowired
    EntityManager entityManager;

    private LimitedSale saveSale(int purchaseLimit) {
        LimitedSale sale = new LimitedSale(
                new Product("TEST-SKU", "Test"),
                30_000L,
                Instant.parse("2020-01-01T00:00:00Z"),
                100,
                purchaseLimit
        );

        saleRepository.save(sale);

        entityManager.flush();

        return sale;
    }

    private BuyerPurchase savePurchase(Long saleId, String buyer) {
        BuyerPurchase purchase = new BuyerPurchase(saleId, new BuyerId(buyer));

        repository.save(purchase);

        entityManager.flush();
        entityManager.clear();

        return purchase;
    }

    private BuyerPurchase reload(Long id) {
        entityManager.flush();
        entityManager.clear();

        return repository.findById(id).orElseThrow();
    }

    @Test
    @DisplayName("R2 ADR-0021 ensureRowExists: BP 행이 없으면 pending=0, confirmed=0으로 만들고 affected rows=1")
    void ensureRowExistsInsertsWhenAbsent() {
        LimitedSale sale = saveSale(1);

        int inserted = repository.ensureRowExists(sale.getId(), "buyer-ensure");

        assertThat(inserted).isEqualTo(1);

        BuyerPurchase bp = repository
                .findByLimitedSaleIdAndBuyerId(sale.getId(), new BuyerId("buyer-ensure"))
                .orElseThrow();
        assertThat(bp.getPendingQuantity()).isZero();
        assertThat(bp.getConfirmedQuantity()).isZero();
    }

    @Test
    @DisplayName("R2 ADR-0021 ensureRowExists: BP 행이 있으면 id = id noop으로 아무 변화도 없다")
    void ensureRowExistsIsNoopWhenPresent() {
        LimitedSale sale = saveSale(2);

        savePurchase(sale.getId(), "buyer-dup");

        // 두 번째 호출: 유니크 충돌이 ON DUPLICATE KEY UPDATE로 삼켜진다 — 트랜잭션이 깨지지 않는다.
        repository.ensureRowExists(sale.getId(), "buyer-dup");

        entityManager.flush();
        entityManager.clear();

        BuyerPurchase bp = repository
                .findByLimitedSaleIdAndBuyerId(sale.getId(), new BuyerId("buyer-dup"))
                .orElseThrow();
        assertThat(bp.getPendingQuantity()).isZero();
        assertThat(bp.getConfirmedQuantity()).isZero();
    }

    @Test
    @DisplayName("R2 ADR-0021 reservePendingQuantity: 조건이 참이면 affected rows=1로 pending을 올린다")
    void reservesWhenWithinLimit() {
        LimitedSale sale = saveSale(2);

        savePurchase(sale.getId(), "buyer-1");

        int updated = repository.reservePendingQuantity(
                sale.getId(), new BuyerId("buyer-1"), 1, sale.getPurchaseLimit());

        assertThat(updated).isEqualTo(1);

        BuyerPurchase bp = repository
                .findByLimitedSaleIdAndBuyerId(sale.getId(), new BuyerId("buyer-1"))
                .orElseThrow();
        assertThat(bp.getPendingQuantity()).isEqualTo(1);
    }

    @Test
    @DisplayName("R2 ADR-0021 reservePendingQuantity: (확보 + 확정 + 수량)이 구매 한도를 넘으면 WHERE가 걸러 affected rows=0")
    void refusesWhenExceedsLimit() {
        LimitedSale sale = saveSale(1);

        savePurchase(sale.getId(), "buyer-1");

        repository.reservePendingQuantity(
                sale.getId(), new BuyerId("buyer-1"), 1, sale.getPurchaseLimit());  // pending = 1 (한도 다 씀)
        entityManager.clear();

        int updated = repository.reservePendingQuantity(
                sale.getId(), new BuyerId("buyer-1"), 1, sale.getPurchaseLimit());

        assertThat(updated).isZero();

        BuyerPurchase bp = repository
                .findByLimitedSaleIdAndBuyerId(sale.getId(), new BuyerId("buyer-1"))
                .orElseThrow();
        assertThat(bp.getPendingQuantity()).isEqualTo(1);
    }

    @Test
    @DisplayName("R8 confirmPayment는 구매 현황의 확보 수량을 판매 확정 수량으로 옮긴다")
    void confirmPaymentMovesPendingToConfirmed() {
        LimitedSale sale = saveSale(1);

        BuyerPurchase purchase = savePurchase(sale.getId(), "buyer-1");

        repository.reservePendingQuantity(
                sale.getId(), new BuyerId("buyer-1"), 1, sale.getPurchaseLimit());

        int updated = repository.confirmPayment(purchase.getId(), 1);

        assertThat(updated).isEqualTo(1);

        BuyerPurchase reloaded = reload(purchase.getId());

        assertThat(reloaded.getPendingQuantity()).isZero();
        assertThat(reloaded.getConfirmedQuantity()).isEqualTo(1);
    }

    @Test
    @DisplayName("R8 확보 수량이 주문 수량보다 적으면 confirmPayment가 바꾼 행이 0이다")
    void confirmPaymentRefusesWhenPendingTooSmall() {
        LimitedSale sale = saveSale(1);

        BuyerPurchase purchase = savePurchase(sale.getId(), "buyer-1");

        int updated = repository.confirmPayment(purchase.getId(), 1);

        assertThat(updated).isZero();
    }

    @Test
    @DisplayName("R2 같은 (한정 판매, 구매자)로 행을 두 번 넣으면 유니크 제약으로 실패한다")
    void uniqueConstraintBlocksDuplicateBuyerPurchase() {
        LimitedSale sale = saveSale(1);

        savePurchase(sale.getId(), "buyer-1");

        assertThatThrownBy(() -> {
            BuyerPurchase duplicate = new BuyerPurchase(sale.getId(), new BuyerId("buyer-1"));

            repository.save(duplicate);

            entityManager.flush();
        }).isInstanceOf(DataIntegrityViolationException.class);
    }
}
