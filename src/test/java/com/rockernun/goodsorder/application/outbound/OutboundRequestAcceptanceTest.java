package com.rockernun.goodsorder.application.outbound;

import com.jayway.jsonpath.JsonPath;
import com.rockernun.goodsorder.adapter.persistence.PersistenceAdapterTest;
import com.rockernun.goodsorder.application.order.port.required.LimitedSaleStore;
import com.rockernun.goodsorder.application.order.port.required.OrderStore;
import com.rockernun.goodsorder.application.outbound.port.provided.RequestOutbound;
import com.rockernun.goodsorder.application.outbound.port.required.AcceptOutbound;
import com.rockernun.goodsorder.domain.order.OrderStatus;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 출고 요청 수용 테스트(Spec 01 목표 3, AC-3.1 ~ AC-3.5, ADR-0016).
 * 결제 API를 MockMvc로 부른다 — 결제 반영이 커밋된 뒤 WMS 스텁이 한 번 불린다.
 * AC-3.2 (c)는 결제 대기 주문으로 RequestOutbound.request를 직접 호출해 R10 사전 가드 자리를 짚는다.
 */
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class OutboundRequestAcceptanceTest extends PersistenceAdapterTest {

    private static final Instant AFTER_SALE_START = Instant.parse("2027-01-01T00:00:00Z");

    @Autowired MockMvc mockMvc;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;
    @Autowired DataSource dataSource;
    @Autowired RequestOutbound requestOutbound;

    @MockitoBean Clock clock;
    @MockitoSpyBean AcceptOutbound acceptOutbound;
    @MockitoSpyBean MarkOutboundRequestedTransaction markOutboundRequestedTransaction;
    @MockitoSpyBean LimitedSaleStore saleStore;
    @MockitoSpyBean OrderStore orderStore;

    @BeforeEach
    void defaultClockAfterSaleStart() {
        org.mockito.BDDMockito.given(clock.instant()).willReturn(AFTER_SALE_START);
    }

    @AfterEach
    void cleanup() {
        tx.execute(s -> {
            em.createNativeQuery("DELETE FROM payment_attempt").executeUpdate();
            em.createNativeQuery("DELETE FROM orders").executeUpdate();
            em.createNativeQuery("DELETE FROM buyer_purchase").executeUpdate();
            em.createNativeQuery("UPDATE limited_sale SET pending_quantity = 0, confirmed_quantity = 0 WHERE id = 1").executeUpdate();
            return null;
        });
    }

    private long placeOrderAs(String buyerId) throws Exception {
        String response = mockMvc.perform(post("/orders")
                        .header("X-Buyer-Id", buyerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":1}"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.parse(response).read("$.orderId", Number.class).longValue();
    }

    /**
     * 테스트 트랜잭션 밖에서 별도 커넥션으로 orders.status를 읽는다.
     * AC-3.1에서 WMS가 불리는 순간 결제 반영 트랜잭션의 커밋이 끝난 상태인지 짚는다.
     */
    private String readOrderStatusInSeparateConnection(long orderId) throws Exception {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement("SELECT status FROM orders WHERE id = ?")) {
            stmt.setLong(1, orderId);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    @Test
    @DisplayName("AC-3.1 결제 반영 커밋 뒤 AcceptOutbound.accept가 1회 호출되고, 호출 순간 다른 커넥션에서 orders.status가 PAID로 보인다")
    void acceptCalledOnceAfterCommit() throws Exception {
        long orderId = placeOrderAs("buyer-31");
        AtomicReference<String> observed = new AtomicReference<>(null);

        doAnswer(invocation -> {
            observed.set(readOrderStatusInSeparateConnection(orderId));
            return null;
        }).when(acceptOutbound).accept(eq(orderId), anyString(), anyInt());

        mockMvc.perform(post("/orders/" + orderId + "/payments")
                        .header("X-Buyer-Id", "buyer-31")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pgApprovalStatus\":\"APPROVED\"}"))
                .andExpect(status().isOk());

        verify(acceptOutbound, Mockito.times(1)).accept(orderId, "SKU-001", 1);
        assertThat(observed.get())
                .as("WMS 호출 순간 orders가 이미 PAID로 커밋됐다 (ADR-0016의 '결제 반영이 커밋된 뒤')")
                .isEqualTo("PAID");
    }

    @Test
    @DisplayName("AC-3.2 (a) PG DECLINED 결제는 AcceptOutbound.accept가 호출되지 않는다")
    void declinedByPgDoesNotCallWms() throws Exception {
        long orderId = placeOrderAs("buyer-32a");

        mockMvc.perform(post("/orders/" + orderId + "/payments")
                        .header("X-Buyer-Id", "buyer-32a")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pgApprovalStatus\":\"DECLINED\"}"))
                .andExpect(status().isOk());

        verify(acceptOutbound, never()).accept(anyLong(), anyString(), anyInt());
    }

    @Test
    @DisplayName("AC-3.2 (b) 결제 반영이 실패하는 결제는 AcceptOutbound.accept가 호출되지 않는다 (confirmPayment doThrow)")
    void applyPaymentFailureDoesNotCallWms() {
        long orderId;
        try {
            orderId = placeOrderAs("buyer-32b");
        } catch (Exception e) {
            throw new AssertionError("placeOrder 실패", e);
        }

        doThrow(new RuntimeException("sale confirmPayment 실패 주입"))
                .when(saleStore).confirmPayment(anyLong(), anyInt());

        // 결제 반영이 실패하므로 결제 API 호출은 ServletException으로 재던져진다. 그 rootCause가
        // 우리가 주입한 예외인 걸 명시적으로 짚는다 — "다른 실패로 스치듯 지나가 verify가 통과하는 사고" 방지.
        assertThatThrownBy(() -> mockMvc.perform(post("/orders/" + orderId + "/payments")
                        .header("X-Buyer-Id", "buyer-32b")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pgApprovalStatus\":\"APPROVED\"}")))
                .hasRootCauseMessage("sale confirmPayment 실패 주입");

        verify(acceptOutbound, never()).accept(anyLong(), anyString(), anyInt());
    }

    @Test
    @DisplayName("AC-3.2 (c) 결제 대기 주문으로 RequestOutbound.request를 직접 불러도 AcceptOutbound.accept가 호출되지 않고, 지금 상태(PENDING_PAYMENT)를 돌려준다 (R10 사전 확인)")
    void requestOnPendingOrderDoesNotCallWms() throws Exception {
        long orderId = placeOrderAs("buyer-32c");

        OrderStatus returned = requestOutbound.request(orderId);

        verify(acceptOutbound, never()).accept(anyLong(), anyString(), anyInt());
        assertThat(returned)
                .as("결제 대기 주문의 지금 상태를 그대로 돌려준다")
                .isEqualTo(OrderStatus.PENDING_PAYMENT);
    }

    @Test
    @DisplayName("AC-3.3 AcceptOutbound.accept가 성공하면 결제 응답 orderStatus와 DB가 모두 OUTBOUND_REQUESTED다")
    void acceptedThenOrderIsOutboundRequested() throws Exception {
        long orderId = placeOrderAs("buyer-33");

        mockMvc.perform(post("/orders/" + orderId + "/payments")
                        .header("X-Buyer-Id", "buyer-33")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pgApprovalStatus\":\"APPROVED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pgApprovalStatus").value("APPROVED"))
                .andExpect(jsonPath("$.orderStatus").value("OUTBOUND_REQUESTED"));

        tx.execute(s -> {
            String orderStatus = (String) em.createNativeQuery(
                            "SELECT status FROM orders WHERE id = :id")
                    .setParameter("id", orderId)
                    .getSingleResult();
            assertThat(orderStatus).isEqualTo("OUTBOUND_REQUESTED");
            return null;
        });
    }

    @Test
    @DisplayName("AC-3.4 AcceptOutbound.accept가 실패하면 결제 응답은 200 APPROVED + orderStatus PAID, DB도 PAID다")
    void acceptFailureKeepsPaid() throws Exception {
        long orderId = placeOrderAs("buyer-34");

        doThrow(new RuntimeException("WMS 접수 실패 주입"))
                .when(acceptOutbound).accept(eq(orderId), anyString(), anyInt());

        mockMvc.perform(post("/orders/" + orderId + "/payments")
                        .header("X-Buyer-Id", "buyer-34")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pgApprovalStatus\":\"APPROVED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pgApprovalStatus").value("APPROVED"))
                .andExpect(jsonPath("$.orderStatus").value("PAID"));

        tx.execute(s -> {
            String orderStatus = (String) em.createNativeQuery(
                            "SELECT status FROM orders WHERE id = :id")
                    .setParameter("id", orderId)
                    .getSingleResult();
            assertThat(orderStatus).isEqualTo("PAID");
            return null;
        });
    }

    @Test
    @DisplayName("AC-3.5 AcceptOutbound.accept가 실패하면 오류 로그에 주문 ID와 실패 사유가 남는다")
    void acceptFailureLogsOrderIdAndCause(CapturedOutput output) throws Exception {
        long orderId = placeOrderAs("buyer-35");

        doThrow(new RuntimeException("WMS 503 Service Unavailable"))
                .when(acceptOutbound).accept(eq(orderId), anyString(), anyInt());

        mockMvc.perform(post("/orders/" + orderId + "/payments")
                        .header("X-Buyer-Id", "buyer-35")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pgApprovalStatus\":\"APPROVED\"}"))
                .andExpect(status().isOk());

        assertThat(output.getAll())
                .contains("출고 요청 실패")
                .contains("orderId=" + orderId)
                .contains("WMS 503 Service Unavailable");
    }

    @Test
    @DisplayName("ADR-0016 AcceptOutbound가 접수한 뒤 주문 상태를 바꾸지 못하면 결제 응답과 DB는 PAID에 머물고, 로그가 남는다 (Spec 01 받아들인 한계 1)")
    void markFailureAfterAcceptKeepsPaidAndLogs(CapturedOutput output) throws Exception {
        long orderId = placeOrderAs("buyer-mark");

        doThrow(new RuntimeException("mark 실패 주입"))
                .when(markOutboundRequestedTransaction).mark(orderId);

        mockMvc.perform(post("/orders/" + orderId + "/payments")
                        .header("X-Buyer-Id", "buyer-mark")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pgApprovalStatus\":\"APPROVED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pgApprovalStatus").value("APPROVED"))
                .andExpect(jsonPath("$.orderStatus").value("PAID"));

        tx.execute(s -> {
            String orderStatus = (String) em.createNativeQuery(
                            "SELECT status FROM orders WHERE id = :id")
                    .setParameter("id", orderId)
                    .getSingleResult();
            assertThat(orderStatus).isEqualTo("PAID");
            return null;
        });

        // AcceptOutbound는 불렸다(접수 성공) + mark만 실패했다.
        verify(acceptOutbound, Mockito.times(1)).accept(eq(orderId), anyString(), anyInt());
        assertThat(output.getAll())
                .contains("출고 요청은 접수됐지만 주문 상태를 바꾸지 못했다")
                .contains("orderId=" + orderId);
    }

    @Test
    @DisplayName("AC-3.4·AC-3.5 결제 반영 커밋 뒤 RequestOutbound 안의 주문 재로드가 실패해도 결제 응답은 200 APPROVED + orderStatus PAID, DB PAID, 로그에 '출고 요청 실패'와 orderId (ADR-0016)")
    void orderReloadFailureAfterCommitKeepsPaidAndLogs(CapturedOutput output) throws Exception {
        long orderId = placeOrderAs("buyer-reload");
        AtomicBoolean afterApply = new AtomicBoolean(false);

        // orderStore.findById는 1단계·3단계에서도 불린다. 결제 반영이 끝난(saleStore.confirmPayment 호출) 뒤부터만
        // RequestOutboundService의 재로드가 실패하도록 플래그로 분기한다.
        doAnswer(invocation -> {
            if (afterApply.get()) {
                throw new RuntimeException("주문 재로드 실패 주입");
            }
            return invocation.callRealMethod();
        }).when(orderStore).findById(orderId);

        doAnswer(invocation -> {
            int result = (int) invocation.callRealMethod();
            afterApply.set(true);
            return result;
        }).when(saleStore).confirmPayment(anyLong(), anyInt());

        mockMvc.perform(post("/orders/" + orderId + "/payments")
                        .header("X-Buyer-Id", "buyer-reload")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pgApprovalStatus\":\"APPROVED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pgApprovalStatus").value("APPROVED"))
                .andExpect(jsonPath("$.orderStatus").value("PAID"));

        tx.execute(s -> {
            String orderStatus = (String) em.createNativeQuery(
                            "SELECT status FROM orders WHERE id = :id")
                    .setParameter("id", orderId)
                    .getSingleResult();
            assertThat(orderStatus).isEqualTo("PAID");
            return null;
        });

        assertThat(output.getAll())
                .contains("출고 요청 실패")
                .contains("orderId=" + orderId)
                .contains("주문 재로드 실패 주입");
    }

    @Test
    @DisplayName("ADR-0016 AcceptOutbound.accept 호출 중 활성 트랜잭션이 없다 — PG 호출과 같은 원칙 (ADR-0015 재사용)")
    void acceptIsCalledOutsideTransaction() throws Exception {
        long orderId = placeOrderAs("buyer-tx");
        AtomicBoolean active = new AtomicBoolean(true);

        doAnswer(invocation -> {
            active.set(TransactionSynchronizationManager.isActualTransactionActive());
            return null;
        }).when(acceptOutbound).accept(eq(orderId), anyString(), anyInt());

        mockMvc.perform(post("/orders/" + orderId + "/payments")
                        .header("X-Buyer-Id", "buyer-tx")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pgApprovalStatus\":\"APPROVED\"}"))
                .andExpect(status().isOk());

        verify(acceptOutbound, Mockito.times(1)).accept(eq(orderId), anyString(), anyInt());
        assertThat(active)
                .as("WMS 호출 중 활성 트랜잭션이 없다 (기본값 true → 호출 없을 때도 통과하는 사고 방지)")
                .isFalse();
    }
}
