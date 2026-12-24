# ADR-0021. 구매 현황의 행 생성과 확보 수량 증가는 UPSERT 한 쿼리로 묶는다

`docs/adr/0021-upsert-for-buyer-purchase.md` · 상태: 채택 · 2026-12-24 · 근거: 나, 2026-12-24 승인

## 맥락

- ADR-0013은 "구매 현황 행이 없는 구매자는 행을 먼저 만든다. 유니크 제약으로 동시 생성을 하나로 좁힌다"와 "구매 한도 이하일 때만 확보 수량을 늘리는 조건부 UPDATE"의 두 결정을 둔다.
- 작업 5(주문 받기 유스케이스)에서 이 두 결정을 두 단계(INSERT IGNORE → SELECT → UPDATE)로 구현했더니, PlaceOrderConcurrencyTest의 AC-1.9(같은 구매자 10건 동시 주문)에서 1213 데드락이 반복해서 재현됐다.
- 원인: MySQL InnoDB에서 INSERT IGNORE가 유니크 충돌에 걸리면 그 행에 shared lock을 쥔다. 뒤이은 `SELECT ... FOR UPDATE`(또는 조건부 UPDATE)가 X lock을 요청하면, 다른 세션이 쥔 S lock과 교차해 데드락이 난다. 세션이 많을수록 체인이 길어진다.
- `findOrCreate`를 `@Transactional(REQUIRES_NEW)`로 분리해 S lock을 즉시 해제하는 방식은 데드락은 피하지만, 요청당 DB 커넥션을 둘(메인 + REQUIRES_NEW) 잡는다. 200명 동시 주문의 AC-1.8에서 Hikari 커넥션 풀이 고갈됐다.

## 결정

- 두 결정의 구현을 `INSERT ... ON DUPLICATE KEY UPDATE` 한 쿼리로 묶는다. 쿼리 안에 R2의 조건을 `IF(...)`로 넣는다.
- `reservePendingQuantity`의 시그니처는 `(limitedSaleId, buyerId, quantity, purchaseLimit)`이다. `findOrCreate` 포트 메서드는 없앤다. "행이 없으면 만들기"는 UPSERT의 INSERT 분기가 맡는다.
- affected rows의 숫자 의미는 다음과 같다. MySQL Connector/J의 `useAffectedRows=true`(아래 "지키는 곳" 참조)에 의존한다.
    - 1: 새 행을 INSERT로 만들었다 → 성공.
    - 2: 기존 행의 pending을 바꿨다 → 성공.
    - 0: 기존 행이 있지만 `IF`의 조건이 거짓이어서 pending이 그대로다 → 구매 한도 초과(PURCHASE_LIMIT_EXCEEDED).
- 애플리케이션 서비스는 affected rows가 0이면 `PurchaseLimitExceededException`을 던진다.

## 결과

- 두 세션 이상이 같은 `(limited_sale_id, buyer_id)`로 UPSERT를 호출해도, 동일 유니크 인덱스 레코드의 X lock 하나로 직렬화된다. S lock과의 교차가 없으므로 1213 데드락 패턴이 성립하지 않는다.
- 요청당 DB 커넥션은 메인 트랜잭션 하나다. REQUIRES_NEW를 쓰지 않는다. 운영 리소스 사용이 두 배가 되지 않는다.
- R16(주문 받기는 한 트랜잭션) 그대로다. UPSERT는 애플리케이션 서비스의 메인 트랜잭션 안에서 실행된다.
- ADR-0013의 두 결정(구매 현황 행 개념, 조건부 UPDATE)은 그대로다. 이 ADR은 두 결정의 **구현 전략**을 정한다.
- ADR-0014의 순서(구매 현황 → 주문 저장 → 한정 판매)도 그대로다. UPSERT는 "구매 현황" 단계의 안쪽에서 끝난다.

## 지키는 곳

- `src/main/java/com/rockernun/goodsorder/adapter/persistence/purchase/BuyerPurchaseJpaRepository.java`: 네이티브 UPSERT 쿼리.
- `src/main/resources/application.yml`: `spring.datasource.hikari.data-source-properties.useAffectedRows: true`. 이 설정이 빠지면 unchanged 분기가 0이 아니라 matched=1을 돌려주고, 한도 초과 분기가 성공으로 잘못 판정된다.
- `src/test/java/com/rockernun/goodsorder/adapter/persistence/purchase/BuyerPurchaseJpaRepositoryTest.java`: UPSERT의 세 분기(INSERT=1, UPDATE-changed=2, UPDATE-unchanged=0)를 각각 짚는 테스트. `useAffectedRows` 의존을 테스트가 짚는다.
- `src/test/java/com/rockernun/goodsorder/application/order/PlaceOrderConcurrencyTest.java`: AC-1.9가 같은 구매자 10건 동시 주문에서 데드락 없이 1 성공 / 9 PURCHASE_LIMIT_EXCEEDED를 짚는다.

## 버린 대안

- **INSERT IGNORE + SELECT FOR UPDATE**: duplicate 시 세션들이 같은 행에 S lock을 쥔 상태에서 FOR UPDATE의 X lock을 요청해 데드락(1213) 체인이 만들어진다. AC-1.9에서 재현.
- **INSERT IGNORE를 `@Transactional(REQUIRES_NEW)`로 분리**: 데드락은 사라지지만 요청당 커넥션 둘을 쥐어 Hikari 풀이 고갈된다. AC-1.8(200명 동시)에서 `CannotCreateTransactionException`으로 깨짐.
- **SELECT → 없으면 INSERT, 잡고 재시도**: 유니크 충돌이 전체 트랜잭션 롤백을 유발해 ADR-0013의 "유니크 충돌로 롤백하지 않는다"를 어긴다.
