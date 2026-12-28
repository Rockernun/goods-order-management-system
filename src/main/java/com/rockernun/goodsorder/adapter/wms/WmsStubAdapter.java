package com.rockernun.goodsorder.adapter.wms;

import com.rockernun.goodsorder.application.outbound.port.required.AcceptOutbound;
import org.springframework.stereotype.Component;

/**
 * WMS 출고 요청 접수 어댑터(ADR-0001, ADR-0016). Spec 01 L28의 WMS 스텁 계약을 그대로 따른다:
 * "WMS 스텁의 계약(슬라이스 1): 출고 요청을 언제나 접수한다. 출고 요청이 실패하는 경우는
 * 테스트에서 실패하는 어댑터를 끼워 만든다."
 *
 * 실패 모드는 어댑터 안이 아니라 테스트의 Mockito가 주입한다. 그래야 어댑터는 운영에서 늘
 * 같은 모양을 유지하고, 실패 주입의 범위도 테스트 안에 산다.
 */
@Component
class WmsStubAdapter implements AcceptOutbound {

    @Override
    public void accept(Long orderId, String sku, int orderQuantity) {
        // 언제나 접수. 슬라이스 3에서 Kafka 어댑터로 바꾼다(H5). 실제 WMS 연동은 Spec 01 L131의 범위 밖.
    }
}
