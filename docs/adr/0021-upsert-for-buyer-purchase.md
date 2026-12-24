# ADR-0021. 구매 현황의 행 생성과 확보 수량 증가는 두 트랜잭션으로 나눈다

`docs/adr/0021-upsert-for-buyer-purchase.md` · 상태: 채택 · 2026-12-24 · 근거: 나, 2026-12-24 승인 · 고침: 2026-12-24 (PR #6 리뷰 반영 — UPSERT 하나에서 1-A의 두 트랜잭션으로)

## 맥락

- ADR-0013은 "구매 현황 행이 없는 구매자는 행을 먼저 만든다. 유니크 제약으로 동시 생성을 하나로 좁힌다"와 "구매 한도 이하일 때만 확보 수량을 늘리는 조건부 UPDATE"의 두 결정을 둔다.
- 작업 5의 첫 구현(INSERT IGNORE → SELECT → UPDATE 세 단계)이 같은 구매자의 동시 주문에서 1213 데드락을 만들었다. INSERT IGNORE가 duplicate에 shared lock을 걸고, 뒤 UPDATE의 X lock이 그 S와 교차했다.
- 그 뒤 PR #6의 첫 설계(UPSERT 하나: `INSERT ... ON DUPLICATE KEY UPDATE pending = IF(...)`)는 같은 구매자의 경합을 unique index의 X lock으로 직렬화했지만, **품절 뒤 같은 구매자가 동시에 주문**하면 UPSERT의 기존 행 분기가 unique index의 next-key lock과 PRIMARY supremum의 X lock을 쥐어 새 세션의 INSERT 시도와 교차한다. 리뷰어가 MySQL 8.0.46에서 10건 × 20회 실측해 154/200건에서 1213 데드락을 봤다.
- UPSERT는 `useAffectedRows=true` 설정에도 의존했다. 이 설정은 앱의 모든 UPDATE 반환값을 바꾼다(찾았지만 값이 그대로인 UPDATE가 0을 돌려준다). 한 유스케이스의 감지 로직이 전역 설정에 숨은 의존이 되는 결.
- REQUIRES_NEW로 INSERT IGNORE를 떼어내는 길은 데드락은 피하지만 요청당 DB 커넥션을 둘(메인 + REQUIRES_NEW) 쥐어 HikariCP 공식의 최소 풀 크기(`Tn × (Cm − 1) + 1`)가 200 스레드에서 201로 뛴다. 테스트에서 커넥션 풀 잠김이 재현됐다.

## 결정

- 구매 현황 행 생성과 확보 수량 증가를 **두 트랜잭션으로 나누고 차례로** 호출한다. 중첩하지 않는다.
    1. **주문 트랜잭션 밖**: `BuyerPurchaseStore.ensureExists(saleId, buyerId)`. 어댑터의 짧은 자기 트랜잭션이다. `INSERT ... ON DUPLICATE KEY UPDATE id = id`로 행만 만들고(없으면) 또는 아무것도 바꾸지 않고(있으면) 바로 커밋한다. 유니크 충돌은 `ON DUPLICATE KEY UPDATE`로 삼켜져 예외가 올라오지 않는다.
    2. **주문 트랜잭션 안**: `BuyerPurchaseStore.reservePendingQuantity(saleId, buyerId, qty, purchaseLimit)`. 조건부 UPDATE 하나. WHERE 절에 `pending + confirmed + :qty <= :purchaseLimit`를 둔다. 바뀐 행 수가 1이면 성공, 0이면 한도 초과(WHERE가 걸러서 UPDATE가 실행되지 않은 것).
- 호출 순서는 R3·R4를 먼저 확인한 뒤 ensureExists → (주문 트랜잭션: 조건부 UPDATE → Order 저장 → Sale 확보 수량 증가)이다. ADR-0014 순서는 그대로다.
- `useAffectedRows` 설정은 둔다. 조건부 UPDATE는 "WHERE가 거짓이어서 UPDATE 자체가 돌지 않은" 경우만 0을 돌려주고, "찾았지만 값이 그대로인 UPDATE"는 생기지 않으므로 드라이버 기본값(`useAffectedRows=false`: matched rows)에서도 숫자 의미가 뒤틀리지 않는다.
- 구매자 ID의 대소문자를 구별한다. V4 마이그레이션으로 `buyer_purchase.buyer_id`와 `orders.buyer_id`를 `CHARACTER SET ascii COLLATE ascii_bin`으로 바꾼다. MySQL 8의 기본 collation(`utf8mb4_0900_ai_ci`)이 `buyer-1`과 `BUYER-1`을 같은 키로 보는 실수를 막는다.

## 결과

- 품절 뒤 같은 구매자가 동시에 주문해도 1213 데드락이 성립하지 않는다 — UPSERT의 duplicate 분기와 새 INSERT의 next-key lock 교차가 사라진다. 조건부 UPDATE만 남은 주문 트랜잭션의 lock은 unique index 레코드 X lock 하나다.
- 요청당 DB 커넥션은 메인 한 개다. REQUIRES_NEW의 풀 잠김 문제가 없다. (ensureExists의 짧은 커밋이 끝난 뒤 주문 트랜잭션이 시작하므로, 같은 요청에서 두 커넥션을 동시에 쥐지 않는다.)
- R16(주문 받기는 한 트랜잭션)은 "수량이 바뀌는 경로는 한 트랜잭션"으로 읽는다. ensureExists는 수량 0의 빈 행을 만드는 셈이므로 R16을 어기지 않는다 — 빈 행 자체는 다음 주문에서 다시 쓰이고, 수량 변화(확보·확정)는 모두 주문 트랜잭션 안에서 일어난다.
- ADR-0013의 두 결정(구매 현황 행 개념, 조건부 UPDATE)은 그대로다. 이 ADR은 두 결정의 **실행 자리(어느 트랜잭션에서)**를 정한다.
- ADR-0014의 순서(구매 현황 → 주문 저장 → 한정 판매)도 그대로다. ensureExists는 "구매 현황 → …"의 가장 앞에 선다.

## 지키는 곳

- `src/main/java/com/rockernun/goodsorder/adapter/persistence/purchase/BuyerPurchaseJpaRepository.java`: `ensureRowExists`(네이티브 UPSERT, noop 분기)와 `reservePendingQuantity`(JPQL 조건부 UPDATE).
- `src/main/java/com/rockernun/goodsorder/adapter/persistence/purchase/BuyerPurchaseStoreJpaAdapter.java`: `ensureExists`에만 `@Transactional`을 건다. `reservePendingQuantity`는 호출자의 트랜잭션에 참여한다.
- `src/main/java/com/rockernun/goodsorder/application/order/PlaceOrderService.java` + `PlaceOrderTransaction.java`: 첫 bean은 트랜잭션 없이 R3·R4 확인과 ensureExists 호출, 둘째 bean은 주문 트랜잭션. Spring 프록시의 self-invocation 문제를 bean 두 개로 피한다.
- `src/main/resources/db/migration/V4__buyer_id_ascii_bin.sql`: `buyer_id` 컬럼을 `ascii_bin`으로.
- `src/test/java/com/rockernun/goodsorder/adapter/persistence/purchase/BuyerPurchaseJpaRepositoryTest.java`: ensureRowExists의 INSERT·noop 두 분기와 조건부 UPDATE의 세 분기.
- `src/test/java/com/rockernun/goodsorder/application/order/PlaceOrderConcurrencyTest.java`: 같은 구매자 10건 동시 주문(AC-1.9)과 **품절 뒤** 같은 구매자 10건 동시 주문(1213 데드락 체인 없음).
- `src/test/java/com/rockernun/goodsorder/adapter/web/order/PlaceOrderAcceptanceTest.java`: `ADR_0021_구매자_ID_대소문자` 중첩이 `buyer-case`와 `BUYER-CASE`가 다른 구매자임을 짚는다.

## 버린 대안

- **INSERT ... ON DUPLICATE KEY UPDATE pending = IF(...)의 UPSERT 하나**: 행 생성과 수량 증가가 원자적이지만, 품절 뒤 같은 구매자의 동시 주문에서 기존 행 분기가 unique index의 next-key lock과 PRIMARY supremum의 X lock을 쥐어 새 세션의 INSERT 시도와 교차해 1213 데드락이 확률적으로 재현된다(리뷰어 실측 154/200건). `useAffectedRows=true`에 대한 전역 의존도 숨은 결합이다.
- **INSERT IGNORE + `SELECT ... FOR UPDATE`**: duplicate 시 세션들이 같은 행에 shared lock을 쥔 상태에서 FOR UPDATE의 X lock을 요청해 데드락이 즉시 재현된다. AC-1.9에서 처음 봤다.
- **INSERT IGNORE를 `@Transactional(REQUIRES_NEW)`로 분리**: 데드락은 사라지지만 요청당 커넥션 둘을 쥐어 HikariCP 공식의 최소 풀 크기(`Tn × (Cm − 1) + 1` = 200 × 1 + 1 = 201)를 넘기면 풀 잠김이 생긴다. AC-1.8(200명 동시)에서 `CannotCreateTransactionException`으로 재현됐다. 이 설계 자체가 "요청당 커넥션 수"를 두 배로 쓰므로 운영 리소스를 크게 가져간다.
- **한 트랜잭션에서 SELECT → 없으면 INSERT → 잡고 재시도**: Hibernate 7.4.15의 `ExceptionConverterImpl`이 유니크 충돌 예외(Converter의 "JPA 예외로 둘 네 가지"에 들지 않는 모든 JDBC 예외)를 `PersistenceException`으로 바꾸면서 트랜잭션을 `rollback-only`로 표시한다. 같은 트랜잭션에서 잡고 이어 갈 수 없다.
