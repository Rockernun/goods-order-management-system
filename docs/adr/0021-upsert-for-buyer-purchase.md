# ADR-0021. 구매 현황의 행 생성과 확보 수량 증가는 두 트랜잭션으로 나눈다

`docs/adr/0021-upsert-for-buyer-purchase.md` · 상태: 채택 · 2026-12-24 · 근거: 나, 2026-12-24 승인 · 고침: 2026-12-24 (PR #6 리뷰 반영 — UPSERT 하나에서 1-A의 두 트랜잭션으로), 2026-12-24 (PR #6 2차 리뷰 반영 — 데드락 원리 정정, useAffectedRows "두지 않는다", "Testcontainers 우연히 case-sensitive" 제거, Propagation.NEVER 가드, 두 분기·동시 커넥션·대가 문구), 2026-12-24 (PR #6 3차 리뷰 반영 — REQUIRES_NEW 풀 크기 문구 `Tn+1(200 스레드에서 201)보다 작을 때(기본 10)`), 2026-12-25 (PR #6 퀴즈 리뷰 반영 — 조건부 UPDATE "실행되지 않는다"의 틀린 표현을 "실행되어 X 레코드 락을 걸지만 바꾸는 행이 없다"로)

## 맥락

- ADR-0013은 "구매 현황 행이 없는 구매자는 행을 먼저 만든다. 유니크 제약으로 동시 생성을 하나로 좁힌다"와 "구매 한도 이하일 때만 확보 수량을 늘리는 조건부 UPDATE"의 두 결정을 둔다.
- 작업 5의 첫 구현(INSERT IGNORE → SELECT → UPDATE 세 단계)이 같은 구매자의 동시 주문에서 1213 데드락을 만들었다. INSERT IGNORE가 duplicate에 shared lock을 걸고, 뒤 UPDATE의 X lock이 그 S와 교차했다.
- 그 뒤 PR #6의 첫 설계(UPSERT 하나: `INSERT ... ON DUPLICATE KEY UPDATE pending = IF(...)`)는 같은 구매자의 경합을 unique index 레코드 X lock으로 직렬화했지만, **품절 뒤 같은 구매자가 동시에 주문**하면 1213 데드락이 돌아왔다. 메커니즘은 다음과 같다. (a) 새 행을 INSERT한 트랜잭션 A가 Sale 확보 실패로 롤백하면 그 행이 지워진다. (b) 뒤에 줄 선 같은 구매자의 다른 트랜잭션들은 A의 새 행에 X next-key lock을 요청하고 기다리던 중이다. 행이 지워지자 각자 그 자리(unique 인덱스의 supremum)의 갭 X lock을 쥔다. 갭 lock끼리는 함께 쥘 수 있다. (c) 각자 그 갭에 insert intention lock을 추가로 요청한다. 갭 X와 insert intention은 호환되지 않으므로 서로의 갭 X에 막혀 못 진행 — 순환이 된다. InnoDB의 데드락 기록(`SHOW ENGINE INNODB STATUS`)에 HOLDS `lock_mode X`, WAITING `lock_mode X insert intention`, 자리는 `uq_buyer_purchase_sale_buyer`의 supremum으로 남는다. 리뷰어가 MySQL 8.0.46에서 10건 × 20회 실측해 154/200건에서 재현했다.
- UPSERT는 `useAffectedRows=true` 설정에도 의존했다. 이 설정은 앱의 모든 UPDATE 반환값을 바꾼다(찾았지만 값이 그대로인 UPDATE가 0을 돌려준다). 한 유스케이스의 감지 로직이 전역 설정에 숨은 의존이 되는 결.
- REQUIRES_NEW로 INSERT IGNORE를 떼어내는 길은 데드락은 피하지만 요청당 DB 커넥션을 둘(메인 + REQUIRES_NEW) 동시에 쥔다. HikariCP 공식(`Tn × (Cm − 1) + 1`)에서 Cm=2가 되어 풀이 `Tn + 1`(200 스레드에서 201)보다 작을 때(기본 10) 풀 잠김이 생길 수 있다. 테스트에서 재현됐다.

## 결정

- 구매 현황 행 생성과 확보 수량 증가를 **두 트랜잭션으로 나누고 차례로** 호출한다. 중첩하지 않는다.
    1. **주문 트랜잭션 밖**: `BuyerPurchaseStore.ensureExists(saleId, buyerId)`. 어댑터의 짧은 자기 트랜잭션이다. `INSERT ... ON DUPLICATE KEY UPDATE id = id`로 행만 만들고(없으면) 또는 아무것도 바꾸지 않고(있으면) 바로 커밋한다. 유니크 충돌은 `ON DUPLICATE KEY UPDATE`로 삼켜져 예외가 올라오지 않는다.
    2. **주문 트랜잭션 안**: `BuyerPurchaseStore.reservePendingQuantity(saleId, buyerId, qty, purchaseLimit)`. 조건부 UPDATE 하나. WHERE 절에 `pending + confirmed + :qty <= :purchaseLimit`를 둔다. 바뀐 행 수가 1이면 성공, 0이면 한도 초과(UPDATE 문은 그 행을 찾아 잠그지만 WHERE의 한도 조건이 거짓이라 바꾸는 행이 없다).
- 호출 순서는 R3·R4를 먼저 확인한 뒤 ensureExists → (주문 트랜잭션: 조건부 UPDATE → Order 저장 → Sale 확보 수량 증가)이다. ADR-0014 순서는 그대로다.
- `useAffectedRows` 설정은 두지 않는다. 조건부 UPDATE는 WHERE의 한도 조건에 맞는 행이 없을 때만 0을 돌려주고, 조건이 참이면 qty >= 1이라 값이 반드시 바뀌므로 "찾았지만 값이 그대로인 UPDATE"는 생기지 않는다. 드라이버 기본값(`useAffectedRows=false`: matched rows)에서도 숫자 의미가 뒤틀리지 않는다.
- `PlaceOrderService.place`에 `@Transactional(propagation = NEVER)`를 단다. 바깥 트랜잭션에서 호출되면 `ensureExists`가 그 트랜잭션에 합류해 "품절 뒤 같은 구매자 동시 주문"의 데드락이 조용히 돌아온다. NEVER가 그 호출을 `IllegalTransactionStateException`으로 바로 드러낸다.
- 구매자 ID의 대소문자를 구별한다. V4 마이그레이션으로 `buyer_purchase.buyer_id`와 `orders.buyer_id`를 `CHARACTER SET ascii COLLATE ascii_bin`으로 바꾼다. Testcontainers 2.0.5의 MySQL 이미지는 기본 my.cnf에 collation 설정이 없어 컬럼이 `utf8mb4_0900_ai_ci`가 된다. V4 없이 `caseSensitiveBuyerIds` 테스트를 돌리면 두 번째 주문이 409로 떨어지는 red가 그대로 재현된다.

## 결과

- 같은 구매자가 동시에 주문해도 1213 데드락 체인이 성립하지 않는다. 주문 트랜잭션은 BP 행을 INSERT하지 않으므로, 어느 트랜잭션의 롤백도 **다른 트랜잭션이 기다리는 행**을 지우지 않는다. 구매 현황 쪽 잠금은 그 행 하나의 레코드 락뿐이다 — `uq_buyer_purchase_sale_buyer`와 PRIMARY 모두 `X, REC_NOT_GAP`. 갭 lock과 insert intention lock의 순환이 처음부터 없다.
- 한 요청 안에서 **동시에 쥐는** DB 커넥션은 하나다. 판매 읽기, 행 만들기(ensureExists), 주문 트랜잭션이 차례로 쓴다. REQUIRES_NEW처럼 두 커넥션을 겹쳐 쥐지 않으므로 Hikari 풀 잠김이 없다.
- R16(주문 받기는 한 트랜잭션)은 "수량이 바뀌는 경로는 한 트랜잭션"으로 읽는다. ensureExists는 수량 0의 빈 행을 만드는 셈이므로 R16을 어기지 않는다 — 빈 행 자체는 다음 주문에서 다시 쓰이고, 수량 변화(확보·확정)는 모두 주문 트랜잭션 안에서 일어난다.
- ADR-0013의 두 결정(구매 현황 행 개념, 조건부 UPDATE)은 그대로다. 이 ADR은 두 결정의 **실행 자리(어느 트랜잭션에서)**를 정한다.
- ADR-0014의 순서(구매 현황 → 주문 저장 → 한정 판매)도 그대로다. ensureExists는 "구매 현황 → …"의 가장 앞에 선다.
- 별개의 관찰: `PRIMARY supremum X lock`은 UPSERT의 기존 행 분기가 커밋까지 쥐어 새 구매자의 INSERT를 막아 1205(lock wait timeout)로 보였다. 1-A에서는 `ensureExists`가 짧은 자기 트랜잭션에서만 그 lock을 쥐었다가 즉시 푸므로 다른 구매자의 INSERT가 길게 막히지 않는다.
- **대가**: 거부된 주문도 BP의 0/0 행을 남긴다. AC-1.8에서 200명이 주문하면 BP 테이블에는 200행이 생긴다. 그 중 100행만 `pending > 0`이다. 빈 행은 같은 구매자의 다음 주문에서 그대로 쓰인다.

## 지키는 곳

- `src/main/java/com/rockernun/goodsorder/adapter/persistence/purchase/BuyerPurchaseJpaRepository.java`: `ensureRowExists`(네이티브 UPSERT, noop 분기)와 `reservePendingQuantity`(JPQL 조건부 UPDATE).
- `src/main/java/com/rockernun/goodsorder/adapter/persistence/purchase/BuyerPurchaseStoreJpaAdapter.java`: `ensureExists`에만 `@Transactional`을 건다. `reservePendingQuantity`는 호출자의 트랜잭션에 참여한다.
- `src/main/java/com/rockernun/goodsorder/application/order/PlaceOrderService.java`: `@Transactional(propagation = NEVER)`가 바깥 트랜잭션의 합류를 막는다. `PlaceOrderTransaction`(별도 bean)이 주문 트랜잭션을 담당해 Spring 프록시의 self-invocation 문제를 bean 두 개로 피한다.
- `src/main/resources/db/migration/V4__buyer_id_ascii_bin.sql`: `buyer_id` 컬럼을 `ascii_bin`으로.
- `src/test/java/com/rockernun/goodsorder/adapter/persistence/SchemaCollationTest.java`: V4가 돌았는지를 `information_schema.COLUMNS`의 `COLLATION_NAME = 'ascii_bin'`으로 직접 짚는다.
- `src/test/java/com/rockernun/goodsorder/adapter/persistence/purchase/BuyerPurchaseJpaRepositoryTest.java`: ensureRowExists의 INSERT·noop 두 분기와 조건부 UPDATE의 두 분기(바뀐 행 1, 바뀐 행 0).
- `src/test/java/com/rockernun/goodsorder/application/order/PlaceOrderConcurrencyTest.java`: 같은 구매자 10건 동시 주문(AC-1.9)과 **품절 뒤** 같은 구매자 10건 동시 주문(1213 데드락 체인 없음).
- `src/test/java/com/rockernun/goodsorder/application/order/PlaceOrderTxGuardTest.java`: 바깥 트랜잭션 안에서 `place` 호출 → `IllegalTransactionStateException`.
- `src/test/java/com/rockernun/goodsorder/adapter/web/order/PlaceOrderAcceptanceTest.java`: `ADR_0021_구매자_ID_대소문자` 중첩이 `buyer-case`와 `BUYER-CASE`가 다른 구매자임을 짚는다.

## 버린 대안

- **INSERT ... ON DUPLICATE KEY UPDATE pending = IF(...)의 UPSERT 하나**: 행 생성과 수량 증가가 원자적이지만, 품절 뒤 같은 구매자의 동시 주문에서 (a) INSERT한 트랜잭션의 롤백이 다른 트랜잭션이 기다리는 unique 인덱스 supremum의 갭에 영향을 줘, (b) 각자 갭 X lock을 쥔 세션들의 insert intention이 서로 막혀 순환 데드락이 된다. InnoDB 데드락 기록에 HOLDS `X`, WAITING `X insert intention`, 자리는 `uq_buyer_purchase_sale_buyer`의 supremum으로 남는다. 리뷰어 실측 154/200건, 재설계 뒤 0건. 전역 `useAffectedRows=true`에 대한 숨은 결합도 함께 사라졌다.
- **INSERT IGNORE + `SELECT ... FOR UPDATE`**: duplicate 시 세션들이 같은 행에 shared lock을 쥔 상태에서 FOR UPDATE의 X lock을 요청해 데드락이 즉시 재현된다. AC-1.9에서 처음 봤다.
- **INSERT IGNORE를 `@Transactional(REQUIRES_NEW)`로 분리**: 데드락은 사라지지만 요청당 커넥션 둘을 동시에 쥔다. HikariCP 공식의 최소 풀 크기(`Tn × (Cm − 1) + 1`)에서 Cm=2이므로, **풀이 201보다 작으면**(기본 10) 200 스레드에서 풀 잠김이 생길 수 있다. AC-1.8에서 `CannotCreateTransactionException`으로 재현됐다. 같은 요청에 두 커넥션을 쓰는 설계 자체가 운영 리소스를 크게 가져간다.
- **한 트랜잭션에서 SELECT → 없으면 INSERT → 잡고 재시도**: Hibernate 7.4.15의 `ExceptionConverterImpl`이 유니크 충돌 예외(Converter의 "JPA 예외로 둘 네 가지"에 들지 않는 모든 JDBC 예외)를 `PersistenceException`으로 바꾸면서 트랜잭션을 `rollback-only`로 표시한다. 같은 트랜잭션에서 잡고 이어 갈 수 없다.
