package com.rockernun.goodsorder.application.outbound.port.required;

/**
 * WMS 출고 요청 접수 required 포트(ADR-0001, ADR-0020). 슬라이스 1의 어댑터는 WMS 스텁이다.
 * 정상 반환은 접수를 뜻한다. 예외는 실패를 뜻한다. 실패 모드는 테스트의 Mockito가 주입한다.
 * 호출은 DB 트랜잭션 밖에서 이루어진다 — PG 포트와 같은 원칙(ADR-0015의 결과 재사용).
 */
public interface AcceptOutbound {

    void accept(Long orderId, String sku, int orderQuantity);
}
