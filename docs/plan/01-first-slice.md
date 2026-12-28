# Plan 01. 첫 슬라이스: 주문, 결제, 출고 요청

`docs/plan/01-first-slice.md` · 상태: 초안 · 시작: 2026-12-17 · 고침: 2026-12-17 (AI가 고른 곳 1과 4 승인), 2026-12-18 (작업 3과 작업 5의 검증할 내용에 ArchUnit `.allowEmptyShould(true)` 벗기기 문장 추가, 작업 2에서), 2026-12-18 (작업 3·4의 만드는 것에 ADR-0018 반영), 2026-12-18 (작업 4에 `orders` 테이블 이름 메모), 2026-12-18 (작업 4에 수량 컬럼 `updatable="false"` 메모), 2026-12-19 (작업 4에 도메인 reserve·confirmPayment 제거와 값 객체 `<embeddable>` 결정), 2026-12-19 (작업 4의 검증할 내용에 R2 데드락·R8·R14·왕복 추가, R2 "행 없던 구매자"와 "동시"는 작업 5로), 2026-12-24 (작업 5의 만드는 것과 관련에 ADR-0019·0020·0021 반영), 2026-12-24 (PR #6 리뷰 반영 — UPSERT 하나를 ADR-0021의 두 트랜잭션 분리로, V4 ascii_bin, Jackson 수량 파싱, 품절 동시·Sale 실패 주입 테스트), 2026-12-27 (작업 6의 만드는 것과 검증할 내용에 ADR-0006·0014 개정·0015·0020·0021 반영 + 트랜잭션 가드 두 자리), 2026-12-28 (PR #7 2차 리뷰 반영 — 작업 6 메모의 UPDATE·INSERT를 UPDATE로, 바디 입력 거부를 AC-2.9에서 ADR-0006·AI가 고른 곳 13로 재귀속)

## 이 문서를 읽는 법

- 작업 순서와 작업마다 검증할 내용만 적는다. 코드 조각과 ERD는 넣지 않는다(가이드 3절).
- 대상 문서: [Spec 01](../spec/01-order-payment-outbound.md), [Domain 01](../domain/01-limited-sale-order.md), `docs/adr/`의 ADR.
- 작업 하나를 PR 하나로 올린다. 작업이 끝나면 [ ]를 [x]로 바꾼다.
- PR마다 explain-diff식 이해 점검 퀴즈를 건다(킥오프 제안 P9).
- 모든 테스트는 실패하는 것을 먼저 본다(p.95). 테스트 이름에 AC나 R의 ID를 넣는다(가이드 5절).
- AI가 고른 곳은 끝에 모았다.

## 작업

### 1. 프로젝트 뼈대 [x]

- 만드는 것: Gradle 프로젝트 하나, domain·application·adapter 패키지(ADR-0007), MySQL을 띄우는 Docker Compose, Flyway의 첫 마이그레이션, Testcontainers의 MySQL로 도는 빈 통합 테스트(ADR-0017).
- 검증할 내용:
  - 빌드와 테스트가 로컬에서 통과한다.
  - Java와 Spring Boot의 버전을 ADR-0012에 적었다.
- 관련: ADR-0007, ADR-0012, ADR-0017

### 2. 아키텍처 테스트 [x]

- 만드는 것: ArchUnit 테스트. domain은 application, adapter, Spring을 모른다. application은 adapter를 모른다.
- 검증할 내용:
  - 규칙을 어기는 의존을 일부러 넣으면 테스트가 실패한다. 실패를 본 뒤에 그 의존을 지운다.
- 관련: ADR-0007

### 3. 도메인 모델 [x]

- 만드는 것: 한정 판매, 구매 현황, 주문, 결제 시도와 그 상태 전이. 판매 시작 시각은 주입받은 시계로 판단한다. 도메인 클래스는 JPA 제약(`protected` 기본 생성자, 엔티티 클래스·메서드·영속 필드의 `final` 금지)을 지킨다(ADR-0018).
- 검증할 내용(DB 없는 단위 테스트):
  - R3: 판매 시작 시각의 직전에는 거부하고, 같은 순간과 직후에는 받는다.
  - R4: 0과 음수는 거부하고, 1은 받는다.
  - R5: 상태 전이 표에 없는 전이는 실패한다.
  - R6, R7: 결제 대기가 아닌 주문과, 진행 중인 결제 시도가 있는 주문에는 결제 시도를 만들 수 없다.
  - R8, R9: 승인과 거절 뒤의 상태와 수량이 맞다.
  - R10: 결제 완료가 아닌 주문은 출고 요청됨으로 바뀌지 않는다.
  - R11: 결제 금액은 주문할 때의 판매 가격과 주문 수량의 곱이다.
  - R13, R14: 다시 결제하면 결제 시도가 새로 생기고, 거절된 결제 시도는 남는다.
  - `ArchitectureTest`에서 `that` 절이 `com.rockernun.goodsorder.domain..`인 세 규칙(`@DisplayName`이 `ADR-0007 domain은 application을 모른다`, `ADR-0007 domain은 adapter를 모른다`, `ADR-0007 domain은 Spring을 모른다`)에서 `.allowEmptyShould(true)`를 지운다. domain 패키지에 클래스가 하나 이상 있으므로 더는 필요하지 않다. 지운 뒤 세 규칙이 그대로 초록인지 확인한다.
- 관련: Domain 01, ADR-0007

### 4. 영속성 어댑터 [x]

- 만드는 것: Flyway 스키마(V2부터 새 마이그레이션으로 쓴다. 이미 적용된 V1은 고치지 않는다), 한정 판매의 시작 데이터, 도메인 클래스의 `@Entity`와 `orm.xml` 매핑(ADR-0018), 저장소, 판매 할당량과 구매 현황의 조건부 UPDATE, 주문의 낙관적 락, PG 거래 ID의 유니크 제약. `Order`의 테이블 이름은 SQL 예약어 `ORDER`를 피해 `orders`로 둔다. 한정 판매와 구매 현황의 수량(확보 수량, 판매 확정 수량)은 어댑터의 UPDATE 문으로만 바꾼다(ADR-0003, ADR-0013, R8). `orm.xml`에서 수량 컬럼은 `updatable="false"`로 매핑해 JPA의 변경 감지가 덮어쓰지 못하게 한다. 도메인의 `reserve`와 `confirmPayment` 메서드는 **제거한다**. 수량 접근은 getter만 남긴다. 값 객체(`Product`, `BuyerId`)는 `orm.xml`의 `<embeddable>`로 매핑한다. 도메인 클래스에 `@Embeddable`은 붙이지 않는다(ADR-0018).
- 검증할 내용(Testcontainers의 MySQL):
  - R1: 남은 수량이 모자라면 조건부 UPDATE가 바꾼 행은 0이다.
  - R2: 구매 한도를 넘으면 구매 현황의 조건부 UPDATE가 바꾼 행은 0이다. 구매 한도는 호출자가 인자로 넘긴다(limited_sale 서브쿼리는 ADR-0014 순서의 교차에서 데드락을 일으킨다). "구매 현황 행이 없던 구매자"의 흐름(행 생성 → UPDATE)은 작업 5의 유스케이스가 짚는다.
  - R2: 같은 (한정 판매, 구매자)로 구매 현황 행을 두 번 넣으면 유니크 제약으로 실패한다(순차 두 번 INSERT로 짚는다). 동시 생성 경쟁은 작업 5의 AC-1.9가 통합 짚는다.
  - R2: ADR-0014 순서로 두 주문이 교차해도 데드락이 나지 않는다(R2 쿼리가 limited_sale 서브쿼리를 쓰지 않는 것을 짚는다).
  - R8: confirmPayment의 조건부 UPDATE가 "확보 수량 >= 주문 수량"일 때만 바뀐 행 1을 돌려준다. 승인 반영 때 쓰인다.
  - R7: 같은 주문을 두 트랜잭션이 고치면 늦은 쪽이 낙관적 락 충돌로 실패한다.
  - R15: 같은 PG 거래 ID를 두 번 넣으면 실패한다.
  - R14: 결제 시도가 있는 주문을 지우려 하면 FK가 막는다(ON DELETE CASCADE를 쓰지 않는다).
  - 시작 데이터: 판매 할당량 100개, 구매 한도 1개, 판매 가격 30,000원.
  - 왕복: LimitedSale과 Order를 저장했다가 다시 읽어 모든 필드가 같은지 확인한다. saleStartAt은 마이크로초 정밀도로 둘러본다.
- 관련: ADR-0003, ADR-0013, ADR-0017

### 5. 주문하기 [x]

- 만드는 것: 주문 받기 유스케이스(R16의 트랜잭션, ADR-0014의 순서), 구매자 ID 헤더 확인, 주문하기 API. 애플리케이션 포트는 `provided`와 `required`로 나눈다(ADR-0020). 유스케이스 인터페이스는 동사구(`PlaceOrder`), 메서드는 짧은 동사(`place`), 구현은 `PlaceOrderService`다(ADR-0020). `BuyerId`는 생성자에서 null·공백·형식을 검증한다(AC-1.1, AC-1.10). 판매 시작 시각 비교에 `Clock` 빈을 주입해 테스트에서 `@MockitoBean`으로 바꿔 끼운다. 구매 현황의 "행 생성 + 조건부 UPDATE"는 두 트랜잭션으로 나눈다(ADR-0021의 1-A): `ensureExists`는 짧은 자기 트랜잭션에서 `INSERT ... ON DUPLICATE KEY UPDATE id = id`로 행만 만들어 커밋하고, 주문 트랜잭션에서는 조건부 UPDATE로 확보 수량을 올린다. `useAffectedRows` 설정은 두지 않는다. 구매자 ID는 대소문자를 구별한다 — V4 마이그레이션으로 `buyer_id`를 `ascii_bin`으로(ADR-0021). HTTP 응답은 거부 사유 코드를 400(검증)과 409(상태·수량·한도)로 가른다. 본문 파싱 실패(수량 1.5·null·"abc")는 `OrderController`의 로컬 `@ExceptionHandler`가 400 INVALID_QUANTITY로 매핑한다(Jackson `accept-float-as-int: false`, `fail-on-null-for-primitives: true`).
- 검증할 내용:
  - AC-1.1 ~ AC-1.7, AC-1.10: 수용 테스트. 거부 사유의 코드까지 확인한다.
  - AC-1.3: 수량 1.5·null·"abc"·`{}` 네 본문이 모두 400 INVALID_QUANTITY. Jackson 설정과 OrderController 로컬 핸들러를 짚는다.
  - AC-1.5: "행이 없는 구매자가 한도보다 많이 주문"하는 경우도 409 PURCHASE_LIMIT_EXCEEDED. R2는 행이 이미 있는 분기만이 아니라 첫 주문에서도 지킨다.
  - AC-1.8: 판매 할당량 100개에 서로 다른 구매자 200명이 동시에 1개씩 주문한다. 성공 100건, INSUFFICIENT_QUANTITY 100건이다. 한정 판매의 확보 수량은 100이다. DB의 주문 수도 100건이다. 구매자마다 구매 현황의 합은 1 이하다.
  - AC-1.9: 같은 구매자가 동시에 10건 주문한다. 성공 1건, PURCHASE_LIMIT_EXCEEDED 9건이다. 그 구매자의 확보 수량은 1이다. DB의 주문 수 1건, 한정 판매 확보 1, 확정 0을 확인한다.
  - 품절 뒤 같은 구매자가 동시에 10건 주문한다. 10건 모두 INSUFFICIENT_QUANTITY, otherError 0이다(1213 데드락 체인 없음).
  - AC-1.11 두 자리: (a) 주문 저장이 실패하면 BP의 확보 수량이 0으로 되돌아간다(BP 행 자체는 `ensureExists`로 커밋됐으므로 남는다). Sale은 ADR-0014 순서상 아직 건드리지 않았으므로 그대로다. (b) Sale 확보가 실패하면 BP·주문이 모두 되돌아가고, Mock한 Sale.pending은 변화 없음.
  - 구매자 ID 대소문자: `buyer-case`와 `BUYER-CASE`가 다른 행이다.
  - BuyerPurchaseJpaRepository의 `ensureRowExists`(INSERT·noop 두 분기)와 조건부 UPDATE(조건 참=1, 조건 거짓=0) 분기를 각각 짚는다.
  - application 패키지에 첫 클래스가 생기면 `ArchitectureTest`에서 `that` 절이 `com.rockernun.goodsorder.application..`인 규칙(`@DisplayName`이 `ADR-0007 application은 adapter를 모른다`)에서 `.allowEmptyShould(true)`를 지운다. 작업 5보다 일찍 application이 채워지면 그 작업에서 벗긴다. 지운 뒤 이 규칙이 그대로 초록인지 확인한다.
- 관련: Spec 01 목표 1, R1, R2, R16, ADR-0007, ADR-0013, ADR-0014, ADR-0019, ADR-0020, ADR-0021

### 6. 결제하기 [x]

- 만드는 것: 결제 유스케이스(ADR-0015의 세 단계 — 결제 시도 선커밋 → PG 호출 트랜잭션 밖 → 결제 반영; ADR-0014 개정 순서 "구매 현황 → 주문·시도 → 한정 판매"), PG 스텁 어댑터, 결제하기 API. 애플리케이션 포트는 `provided`와 `required`로 나눈다(ADR-0020). 유스케이스 인터페이스는 동사구(`RequestPayment`), 메서드는 짧은 동사(`request`), 구현은 `RequestPaymentService`다. `PgApprovalStatus`(APPROVED/DECLINED)는 요청 바디의 "PG 스텁이 낼 결과" 입력(Spec 01 AI가 고른 곳 13). `PaymentApprovalResult`는 record(상태 + pgTransactionId)로 묶는 "결과" 모양(`~Status`(enum)과 `~Result`(record)를 구별). 유스케이스 최상위 메서드에 `@Transactional(propagation = NEVER)` 가드. `OrderStore.flush()` 포트를 거쳐 Spring Data 리포지토리 프록시의 자동 예외 변환(JPA 예외 → Spring DAO의 `ConcurrencyFailureException` 계열, 1205·1213·version 충돌 포함)을 받는다. `save(managed entity)`는 SQL을 안 보내므로 `orderStore.flush()`로 UPDATE·INSERT를 짚는 자리에 명시 호출한다. HTTP 응답은 404(ORDER_NOT_FOUND, AC-2.2·4.4의 같은 응답 자리), 409(ORDER_NOT_PENDING_PAYMENT, PAYMENT_IN_PROGRESS), 200(결제 결과), 400(헤더·바디 입력 검증).
- 검증할 내용:
  - AC-2.1, AC-2.2, AC-2.4 ~ AC-2.10, AC-2.12, AC-2.13: 수용 테스트. `@DisplayName`에 AC ID와 응답 상태·거부 사유 코드.
  - AC-2.3: 같은 주문에 결제 요청 10건을 동시에 보낸다. PG 스텁이 받은 승인 요청은 1건, 결제 시도는 1개, 끝난 뒤 진행 중인 결제 시도는 0개다. 주문은 결제 완료다. 나머지 9건은 PAYMENT_IN_PROGRESS 또는 ORDER_NOT_PENDING_PAYMENT다.
  - AC-2.9: 요청 본문에 amount·paymentAmount·price를 넣어도 결제 금액은 R11 식(구조적 보장 — `PaymentRequest`가 `pgApprovalStatus`만 받고 Spring Boot 기본으로 모르는 필드 무시).
  - AC-2.11: 결제 반영의 변경 하나가 실패하는 테스트용 어댑터(`@MockitoSpyBean LimitedSaleStore.confirmPayment`에 `doThrow`)를 끼운다. 결제 시도는 REQUESTED, 주문은 PENDING_PAYMENT, 한정 판매·구매 현황 수량은 그대로다(받아들인 한계 2).
  - AC-4.4: 다른 구매자의 주문과 없는 주문에 결제를 요청하면 응답의 상태 코드, 오류 코드, 메시지, 본문 구조가 같다 — `OrderNotFoundException` 하나로 매핑해 자동 보장.
  - 트랜잭션 가드 둘: (1) 바깥 트랜잭션 안에서 `request` 호출 → `IllegalTransactionStateException`. (2) PG 포트 호출 중 `TransactionSynchronizationManager.isActualTransactionActive() == false` — `@MockitoSpyBean ApprovePayment`에 `doAnswer`.
  - SQL 순서 짚기: `saleStore.confirmPayment` 호출 순간 별도 커넥션의 `SELECT ... FOR UPDATE NOWAIT`가 MySQL 3572로 실패 — orders 행이 이미 X lock. `orderStore.flush()`가 Order·PaymentAttempt UPDATE를 먼저 보낸 자리를 짚는다.
  - AC-1.1·AC-1.10 결제 API: X-Buyer-Id 헤더 없음/공백/형식 불량은 각각 400 BUYER_ID_REQUIRED 또는 INVALID_BUYER_ID(Spec 01 L45가 결제하기도 포함).
  - 바디 입력 거부(ADR-0006·Spec 01 AI가 고른 곳 13): 바디가 `{}`이거나 `pgApprovalStatus`가 null이면 400 + 결제 시도 0건. `PaymentRequest`의 compact constructor가 null을 거부. 오류 코드 없이 400(이 입력은 PG 스텁 전용).
  - ArchUnit 규칙 하나 추가: application은 `jakarta.persistence`를 모른다.
- 관련: Spec 01 목표 2, R5, R6 ~ R9, R11, R13 ~ R15, R17, ADR-0006, ADR-0014(개정, 결제 반영 순서 명시), ADR-0015, ADR-0019, ADR-0020, ADR-0021

### 7. 출고 요청 [x]

- 만드는 것: 결제 반영이 커밋된 뒤 WMS 스텁 어댑터를 한 번 부르는 흐름. 접수되면 주문을 출고 요청됨으로 바꾼다.
- 검증할 내용:
  - AC-3.1 ~ AC-3.3: 수용 테스트. 출고 요청은 커밋 뒤에 한 번만 나간다.
  - AC-3.4, AC-3.5: 실패하는 테스트용 WMS 어댑터를 끼운다. 주문은 결제 완료에 머물고, 오류 로그에 주문 ID와 실패 사유가 남는다.
- 관련: Spec 01 목표 3, R10, R12, ADR-0001, ADR-0016

### 8. 조회와 확인용 화면 [ ]

- 만드는 것: 한정 판매 보기 API, 내 주문 목록 API, 확인용 화면 한 장.
- 검증할 내용:
  - AC-4.1 ~ AC-4.3: 수용 테스트.
  - AC-4.5 ~ AC-4.7: 아래의 수동 테스트 절차.
- 관련: Spec 01 목표 4

### 9. 전체 흐름 확인 [ ]

- 검증할 내용:
  - 모든 테스트가 통과한다.
  - 테스트 이름에 AC 36개와 R 17개의 ID가 모두 나온다. 이 확인은 나중에 검사 스크립트로 만든다(토비의 trace 검사, p.94).
  - 수동 테스트 절차를 처음부터 끝까지 한 번 해 본다.
  - Spec 01의 받아들인 한계가 코드에서도 그대로인지 확인한다.

## 수동 테스트 절차 (AC-4.5 ~ AC-4.7)

1. 앱을 실행하고 확인용 화면을 연다.
2. 한정 판매의 상품 이름, 판매 가격, 판매 시작 시각, 남은 수량(100개)을 확인한다.
3. 구매자 ID `buyer-1`, 주문 수량 1로 주문한다. 주문 ID와 결제 대기 상태를 확인한다. 남은 수량이 99개가 된다.
4. 그 주문을 PG 스텁 결과 "거절"로 결제한다. 거절과 결제 대기 상태를 확인한다.
5. 같은 주문을 "승인"으로 다시 결제한다. 승인과 출고 요청됨 상태를 확인한다.
6. 구매자 ID `buyer-2`로 `buyer-1`의 주문을 결제한다. ORDER_NOT_FOUND를 확인한다.
7. `buyer-1`의 내 주문 목록에서 주문 상태, 주문 수량, 결제 금액 30,000원, 마지막 결제 시도의 상태(승인)를 확인한다.
8. `buyer-1`로 다시 주문한다. PURCHASE_LIMIT_EXCEEDED를 확인한다.

## AI가 고른 곳

1과 4는 내가 승인했다(결정 19). 2, 3, 5, 6은 이의 없이 진행한다.

1. 슬라이스 1의 PG 스텁과 WMS 스텁은 주문 시스템 안의 어댑터로 둔다. 별도 프로세스로 빼는 일은 슬라이스 3에서 한다. 슬라이스 1에서는 포트가 스텁의 계약이다. 별도 프로세스로 뺄 때 계약을 문서로 쓴다.
2. Gradle 모듈은 하나다. domain, application, adapter는 패키지로 나누고, 경계는 ArchUnit이 지킨다. 모듈을 나누는 일은 필요해질 때 다시 본다.
3. 동시 테스트의 수: 구매자 200명과 판매 할당량 100개(AC-1.8), 같은 구매자의 주문 10건(AC-1.9), 같은 주문의 결제 10건(AC-2.3).
4. 확인용 화면은 Spring Boot가 내주는 정적 HTML 한 장이다. 화면은 API를 그대로 부른다. 템플릿 엔진과 별도 프런트엔드는 쓰지 않는다.
5. PG 스텁이 낼 결과는 결제하기 요청 본문의 스텁 전용 필드로 받는다. 이 필드는 PG 스텁에만 쓴다.
6. 시작 데이터의 판매 시작 시각은 지난 시각으로 둔다. 판매 시작 전의 경우는 테스트에서 시계를 바꿔 확인한다.
