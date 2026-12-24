package com.rockernun.goodsorder.adapter.persistence.purchase;

import com.rockernun.goodsorder.adapter.persistence.PersistenceAdapterTest;
import com.rockernun.goodsorder.adapter.persistence.sale.LimitedSaleJpaRepository;
import com.rockernun.goodsorder.domain.purchase.BuyerPurchase;
import com.rockernun.goodsorder.domain.sale.LimitedSale;
import com.rockernun.goodsorder.domain.sale.Product;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ADR-0014의 "구매 현황 → 주문 → 한정 판매" 순서로 두 주문이 교차할 때 데드락이 나지 않는지 짚는다.
 * R2 조건부 UPDATE가 구매 한도를 limited_sale 서브쿼리로 읽으면 InnoDB가 limited_sale 행에
 * S 락을 쥐어 둘 다 R1(limited_sale의 X 락)을 기다리다 1213 데드락이 난다.
 * 구매 한도를 인자로 받으면 서브쿼리가 사라져 이 데드락이 없다.
 */
class BuyerPurchaseConcurrencyTest extends PersistenceAdapterTest {

    @Autowired
    BuyerPurchaseJpaRepository bpRepository;

    @Autowired
    LimitedSaleJpaRepository saleRepository;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    EntityManager em;

    @AfterEach
    void cleanup() {
        tx.execute(s -> {
            em.createNativeQuery("DELETE FROM buyer_purchase").executeUpdate();
            em.createNativeQuery("DELETE FROM limited_sale WHERE id != 1").executeUpdate();

            return null;
        });
    }

    @Test
    @DisplayName("R2 ADR-0014 순서로 두 주문이 교차해도 데드락이 나지 않는다")
    void noDeadlockUnderInterleavedOrders() throws Exception {
        Long saleId = tx.execute(s -> {
            LimitedSale sale = new LimitedSale(
                    new Product("TEST-SKU", "Test"),
                    30_000L,
                    Instant.parse("2020-01-01T00:00:00Z"),
                    10,
                    10);

            saleRepository.save(sale);

            return sale.getId();
        });

        int purchaseLimit = 10;

        // BP 행은 미리 만들어 두지 않는다. UPSERT가 첫 호출에서 INSERT로 만든 뒤
        // 교차 상황을 그 뒤 호출로 재현한다. 하지만 "교차 시 데드락 없음"을 가장 깨끗이 짚으려면
        // 두 세션이 동시에 UPDATE 분기를 타야 하므로 BP 행을 먼저 커밋해 둔다.
        tx.execute(s -> {
            bpRepository.reservePendingQuantity(saleId, "a", 0, purchaseLimit);
            bpRepository.reservePendingQuantity(saleId, "b", 0, purchaseLimit);

            return null;
        });

        CountDownLatch bothR2Done = new CountDownLatch(2);

        AtomicReference<Throwable> errorA = new AtomicReference<>();
        AtomicReference<Throwable> errorB = new AtomicReference<>();

        ExecutorService executor = Executors.newFixedThreadPool(2);

        executor.submit(() -> {
            try {
                tx.execute(status -> {
                    bpRepository.reservePendingQuantity(saleId, "a", 1, purchaseLimit);

                    bothR2Done.countDown();

                    try {
                        bothR2Done.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }

                    saleRepository.reservePendingQuantity(saleId, 1);

                    return null;
                });
            } catch (Throwable t) {
                errorA.set(t);

                bothR2Done.countDown();
            }
        });
        executor.submit(() -> {
            try {
                tx.execute(status -> {
                    bpRepository.reservePendingQuantity(saleId, "b", 1, purchaseLimit);

                    bothR2Done.countDown();

                    try {
                        bothR2Done.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }

                    saleRepository.reservePendingQuantity(saleId, 1);

                    return null;
                });
            } catch (Throwable t) {
                errorB.set(t);

                bothR2Done.countDown();
            }
        });

        executor.shutdown();

        boolean terminated = executor.awaitTermination(15, TimeUnit.SECONDS);
        assertThat(terminated).as("두 스레드가 15초 안에 끝나지 않았다 — 데드락 또는 잠금 대기 중").isTrue();

        assertThat(errorA.get()).as("트랜잭션 A 실패").isNull();
        assertThat(errorB.get()).as("트랜잭션 B 실패").isNull();

        LimitedSale reloaded = tx.execute(s -> saleRepository.findById(saleId).orElseThrow());

        assertThat(reloaded.getPendingQuantity()).isEqualTo(2);
    }
}
