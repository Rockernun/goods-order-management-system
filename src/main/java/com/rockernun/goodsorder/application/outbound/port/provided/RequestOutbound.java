package com.rockernun.goodsorder.application.outbound.port.provided;

import com.rockernun.goodsorder.domain.order.OrderStatus;

/**
 * 출고 요청 유스케이스의 provided 포트(ADR-0020). 결제 반영이 커밋된 뒤 결제 유스케이스가 부른다(ADR-0016).
 *
 * 주문이 결제 완료(PAID)면 WMS 스텁에 한 번 보낸다. 접수되면 OUTBOUND_REQUESTED를 돌려준다.
 * 다음 세 자리 중 하나라도 실패하면 PAID를 돌려주고 오류 로그를 남긴다(Spec 01 받아들인 한계 1):
 *   - 주문·한정 판매를 다시 읽지 못한 경우
 *   - WMS 호출 자체가 실패한 경우
 *   - 접수 뒤 주문 상태 변경(mark)이 실패한 경우
 * 주문이 결제 완료가 아니면 WMS를 부르지 않고 지금의 주문 상태(order.getStatus())를 그대로 돌려준다(R10).
 * 어느 경로든 결제 응답은 200 APPROVED 그대로다 — 결제는 이미 커밋됐다.
 */
public interface RequestOutbound {

    OrderStatus request(Long orderId);
}
