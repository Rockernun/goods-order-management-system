package com.rockernun.goodsorder.application.order;

import com.rockernun.goodsorder.adapter.persistence.PersistenceAdapterTest;
import com.rockernun.goodsorder.adapter.persistence.order.OrderJpaRepository;
import com.rockernun.goodsorder.adapter.persistence.purchase.BuyerPurchaseJpaRepository;
import com.rockernun.goodsorder.adapter.persistence.sale.LimitedSaleJpaRepository;
import com.rockernun.goodsorder.application.order.port.provided.PlaceOrder;
import com.rockernun.goodsorder.domain.purchase.BuyerPurchase;
import com.rockernun.goodsorder.domain.sale.LimitedSale;
import com.rockernun.goodsorder.domain.shared.BuyerId;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 주문 받기 유스케이스의 동시성 테스트(AC-1.8, AC-1.9).
 * HTTP 레이어 없이 PlaceOrder를 직접 호출해 어댑터·DB까지의 통합 정합성을 짚는다.
 */
class PlaceOrderConcurrencyTest extends PersistenceAdapterTest {

    private static final Long SEED_SALE_ID = 1L;

    @Autowired PlaceOrder placeOrder;
    @Autowired OrderJpaRepository orderRepo;
    @Autowired LimitedSaleJpaRepository saleRepo;
    @Autowired BuyerPurchaseJpaRepository bpRepo;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;

    @AfterEach
    void cleanup() {
        tx.execute(s -> {
            em.createNativeQuery("DELETE FROM payment_attempt").executeUpdate();
            em.createNativeQuery("DELETE FROM orders").executeUpdate();
            em.createNativeQuery("DELETE FROM buyer_purchase").executeUpdate();
            em.createNativeQuery("UPDATE limited_sale SET pending_quantity = 0 WHERE id = 1").executeUpdate();

            return null;
        });
    }

    @Test
    @DisplayName("AC-1.8 할당량 100개에 서로 다른 구매자 200명 동시 주문: 성공 100, INSUFFICIENT_QUANTITY 100")
    void ac18_200buyersCompeteFor100Quota() throws Exception {
        int threadCount = 200;

        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);

        AtomicInteger success = new AtomicInteger();
        AtomicInteger insufficient = new AtomicInteger();
        AtomicInteger otherError = new AtomicInteger();

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);

        try {
            for (int i = 0; i < threadCount; i++) {
                int idx = i;

                executor.submit(() -> {
                    try {
                        startLatch.await();

                        placeOrder.place(new BuyerId("buyer-" + idx), 1);

                        success.incrementAndGet();
                    } catch (InsufficientQuantityException e) {
                        insufficient.incrementAndGet();
                    } catch (Throwable t) {
                        otherError.incrementAndGet();
                    } finally {
                        doneLatch.countDown();
                    }
                });
            }

            startLatch.countDown();

            boolean finished = doneLatch.await(60, TimeUnit.SECONDS);

            assertThat(finished).as("200 스레드가 60초 안에 끝나지 않았다").isTrue();
        } finally {
            executor.shutdown();

            boolean terminated = executor.awaitTermination(10, TimeUnit.SECONDS);

            assertThat(terminated).isTrue();
        }

        assertThat(success.get()).isEqualTo(100);
        assertThat(insufficient.get()).isEqualTo(100);
        assertThat(otherError.get()).as("예기치 못한 예외 수").isZero();

        tx.execute(s -> {
            LimitedSale sale = saleRepo.findById(SEED_SALE_ID).orElseThrow();

            assertThat(sale.getPendingQuantity()).isEqualTo(100);
            assertThat(sale.getConfirmedQuantity()).isZero();

            assertThat(orderRepo.count()).as("DB의 주문 수 100건").isEqualTo(100);

            List<BuyerPurchase> bps = bpRepo.findAll();

            // 1-A: ensureExists가 200명분 BP 행을 다 커밋한다. 그 중 조건부 UPDATE가 성공한 100건만 pending=1.
            long reserved = bps.stream().filter(bp -> bp.getPendingQuantity() > 0).count();

            assertThat(reserved).isEqualTo(100);

            boolean allWithinLimit = bps.stream().allMatch(bp -> bp.getPendingQuantity() + bp.getConfirmedQuantity() <= 1);

            assertThat(allWithinLimit).as("각 구매자의 구매 현황 합은 1 이하").isTrue();

            return null;
        });
    }

    @Test
    @DisplayName("AC-1.9 같은 구매자가 동시 10건 주문: 성공 1, PURCHASE_LIMIT_EXCEEDED 9")
    void ac19_sameBuyerCompetesFor1Slot() throws Exception {
        int threadCount = 10;

        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);

        AtomicInteger success = new AtomicInteger();
        AtomicInteger limitExceeded = new AtomicInteger();
        AtomicInteger otherError = new AtomicInteger();

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);

        try {
            for (int i = 0; i < threadCount; i++) {
                executor.submit(() -> {
                    try {
                        startLatch.await();

                        placeOrder.place(new BuyerId("buyer-same"), 1);

                        success.incrementAndGet();
                    } catch (PurchaseLimitExceededException e) {
                        limitExceeded.incrementAndGet();
                    } catch (Throwable t) {
                        otherError.incrementAndGet();
                    } finally {
                        doneLatch.countDown();
                    }
                });
            }

            startLatch.countDown();

            boolean finished = doneLatch.await(30, TimeUnit.SECONDS);

            assertThat(finished).as("10 스레드가 30초 안에 끝나지 않았다").isTrue();
        } finally {
            executor.shutdown();

            boolean terminated = executor.awaitTermination(10, TimeUnit.SECONDS);

            assertThat(terminated).isTrue();
        }

        assertThat(success.get()).isEqualTo(1);
        assertThat(limitExceeded.get()).isEqualTo(9);
        assertThat(otherError.get()).as("예기치 못한 예외 수").isZero();

        tx.execute(s -> {
            assertThat(orderRepo.count()).as("DB의 주문 수 1건").isEqualTo(1);

            BuyerPurchase bp = bpRepo
                    .findByLimitedSaleIdAndBuyerId(SEED_SALE_ID, new BuyerId("buyer-same"))
                    .orElseThrow();

            assertThat(bp.getPendingQuantity()).isEqualTo(1);
            assertThat(bp.getConfirmedQuantity()).isZero();

            LimitedSale sale = saleRepo.findById(SEED_SALE_ID).orElseThrow();
            assertThat(sale.getPendingQuantity()).as("Sale.pending 1").isEqualTo(1);
            assertThat(sale.getConfirmedQuantity()).as("Sale.confirmed 0").isZero();

            return null;
        });
    }

    @Test
    @DisplayName("품절 뒤 같은 구매자가 동시 10건 주문: 10건 모두 INSUFFICIENT_QUANTITY, otherError 0 (1213 데드락 없음)")
    void soldOutSameBuyer10Concurrent() throws Exception {
        tx.execute(s -> {
            em.createNativeQuery("UPDATE limited_sale SET pending_quantity = 100 WHERE id = 1").executeUpdate();

            return null;
        });

        int threadCount = 10;

        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threadCount);

        AtomicInteger success = new AtomicInteger();
        AtomicInteger insufficient = new AtomicInteger();
        AtomicInteger otherError = new AtomicInteger();

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);

        try {
            for (int i = 0; i < threadCount; i++) {
                executor.submit(() -> {
                    try {
                        startLatch.await();

                        placeOrder.place(new BuyerId("buyer-sold-out-same"), 1);

                        success.incrementAndGet();
                    } catch (InsufficientQuantityException e) {
                        insufficient.incrementAndGet();
                    } catch (Throwable t) {
                        otherError.incrementAndGet();
                    } finally {
                        doneLatch.countDown();
                    }
                });
            }

            startLatch.countDown();

            boolean finished = doneLatch.await(30, TimeUnit.SECONDS);

            assertThat(finished).as("10 스레드가 30초 안에 끝나지 않았다").isTrue();
        } finally {
            executor.shutdown();

            boolean terminated = executor.awaitTermination(10, TimeUnit.SECONDS);

            assertThat(terminated).isTrue();
        }

        assertThat(success.get()).isZero();
        assertThat(insufficient.get()).isEqualTo(10);
        assertThat(otherError.get()).as("1213 Deadlock 등 예기치 못한 예외 수").isZero();
    }
}
