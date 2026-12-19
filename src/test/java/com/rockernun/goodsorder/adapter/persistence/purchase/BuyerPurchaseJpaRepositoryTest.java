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
    @DisplayName("R2 (확보 + 확정 + 주문 수량)이 구매 한도 이하면 조건부 UPDATE가 행 하나를 바꾼다")
    void reservesWhenWithinLimit() {
        LimitedSale sale = saveSale(1);

        BuyerPurchase purchase = savePurchase(sale.getId(), "buyer-1");

        int updated = repository.reservePendingQuantity(purchase.getId(), 1, sale.getPurchaseLimit());

        assertThat(updated).isEqualTo(1);
        assertThat(reload(purchase.getId()).getPendingQuantity()).isEqualTo(1);
    }

    @Test
    @DisplayName("R2 (확보 + 확정 + 주문 수량)이 구매 한도를 넘으면 조건부 UPDATE가 바꾼 행이 0이다")
    void refusesWhenExceedsLimit() {
        LimitedSale sale = saveSale(1);

        BuyerPurchase purchase = savePurchase(sale.getId(), "buyer-1");

        repository.reservePendingQuantity(purchase.getId(), 1, sale.getPurchaseLimit());  // pending = 1 (한도 다 씀)

        int updated = repository.reservePendingQuantity(purchase.getId(), 1, sale.getPurchaseLimit());

        assertThat(updated).isZero();
        assertThat(reload(purchase.getId()).getPendingQuantity()).isEqualTo(1);
    }

    @Test
    @DisplayName("R8 confirmPayment는 구매 현황의 확보 수량을 판매 확정 수량으로 옮긴다")
    void confirmPaymentMovesPendingToConfirmed() {
        LimitedSale sale = saveSale(1);

        BuyerPurchase purchase = savePurchase(sale.getId(), "buyer-1");

        repository.reservePendingQuantity(purchase.getId(), 1, sale.getPurchaseLimit());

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
