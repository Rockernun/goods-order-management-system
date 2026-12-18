# ADR-0019. Lombok을 쓴다

`docs/adr/0019-lombok.md` · 상태: 채택 · 2026-12-18 · 근거: 나, 2026-12-18 · 고침: 2026-12-18 (값 객체의 `@EqualsAndHashCode` 허용)

## 맥락

- ADR-0018이 도메인 클래스에 둘 수 있는 JPA 매핑 애너테이션을 `@Entity` 하나로 좁혔다. 그 결과 getter와 `protected` 기본 생성자는 코드로 손수 쓰여 있다.
- 작업 3을 끝낸 시점에 도메인 클래스 여섯 개(`LimitedSale`, `BuyerPurchase`, `Order`, `PaymentAttempt`, `Product`, `BuyerId`)에 같은 모양의 보일러플레이트(getter, `protected` 기본 생성자)가 반복된다.
- 이 보일러플레이트가 핵심 로직보다 많은 공간을 차지해 읽기와 리뷰를 어렵게 한다.
- ADR-0018의 "도메인 클래스에 두는 애너테이션은 `@Entity` 하나다"는 JPA 매핑 애너테이션을 뜻한다(2026-12-18 고침). JPA가 아닌 애너테이션(예: Lombok)은 이 ADR이 범위를 정한다.

## 결정

- Lombok을 도입한다. Spring Boot의 의존 관리가 버전을 정한다(별도 버전 핀 없음).
- 도메인 애그리거트(엔티티) 클래스에 쓸 수 있는 Lombok 애너테이션은 두 개로 제한한다:
  - `@Getter` (클래스 레벨): 모든 필드에 public getter를 만든다.
  - `@NoArgsConstructor(access = AccessLevel.PROTECTED)` (클래스 레벨): JPA가 요구하는 `protected` 기본 생성자를 만든다.
- 값 객체에는 `@EqualsAndHashCode`를 **쓸 수 있다**. 값 객체는 값이 같으면 같아야 하기 때문이다(예: `BuyerId`, `Product`). 엔티티에는 `@EqualsAndHashCode`를 **쓰지 않는다** — 엔티티의 동등성은 식별자로만 짚어야 하고, 식별자 없이 생성된 상태에서의 동등성 비교가 섞이기 쉽다.
- 공개 생성자와 비즈니스 메서드는 손수 쓴다. 공개 생성자의 검증 로직(R4 같은 것)과 상태 전이 메서드(R5, R6, R7 같은 것)는 Lombok이 대체할 수 없다.
- 두 애너테이션은 ADR-0018과 충돌하지 않는다. Lombok 애너테이션은 소스 레벨이고, 바이트코드에는 생성된 getter 메서드와 생성자만 남는다. ArchUnit의 ADR-0007 규칙은 바이트코드를 보므로 Lombok 애너테이션 자체를 짚지 않는다.
- Lombok은 `compileOnly`와 `annotationProcessor` 두 자리에 더한다. 런타임 의존이 아니라 컴파일 시간 애너테이션 처리기다.

## 결과

- 도메인 클래스에서 수동 getter와 수동 `protected` 기본 생성자가 사라진다. 클래스의 코드 공간이 줄어 핵심 로직이 눈에 들어온다.
- `@Getter`는 `boolean` 필드에 `is...()`, 그 외에는 `get...()` 접근자를 만든다. 지금 도메인에는 `boolean` 필드가 없다.
- `@NoArgsConstructor(PROTECTED)`가 만든 기본 생성자는 모든 필드를 기본값(0, null)으로 둔다. JPA 리플렉션 전용이고, 도메인 코드와 테스트는 공개 생성자를 쓴다.
- 새 도메인 클래스가 생길 때 이 두 애너테이션을 쓴다. 다른 Lombok 애너테이션을 추가하고 싶으면 이 ADR을 고치거나 대체한다.
- Lombok의 프로세서가 IDE와 Gradle 양쪽에서 돌아야 한다. IDE 플러그인(IntelliJ의 Lombok 플러그인 등)이 필요하다.

## 버린 대안

- **`@Data`**: `@Getter`·`@Setter`·`@EqualsAndHashCode`·`@ToString`을 한꺼번에 붙인다.
  - 버린 이유: `@Setter`가 도메인 객체의 불변식을 쉽게 깨뜨린다. `@EqualsAndHashCode`와 `@ToString`의 기본은 모든 필드를 쓰는데, JPA의 지연 로딩 프록시가 걸리면 그 자리에서 터지거나 N+1 쿼리를 유발할 수 있다. 도메인 애그리거트에 흔히 피하는 조합이다.
- **`@EqualsAndHashCode(of = "id")`**: ID 기반 동등성.
  - 버린 이유: 영속화 전(id가 null)과 영속화 후(id가 있음) 객체의 동등성이 다르게 나온다. 지금 슬라이스 1에서는 도메인 객체의 동등성 비교가 필요한 자리가 없다. 필요해지는 자리가 생기면 그때 손으로 쓴다.
- **`@Builder`**: 생성자를 빌더 패턴으로.
  - 버린 이유: 도메인 생성자에 검증(R4 같은 것)이 있고, Lombok 빌더가 그 검증을 흉내 내기 어렵다. 공개 생성자 하나로 충분하다.
- **`@AllArgsConstructor`**: 모든 필드를 받는 생성자.
  - 버린 이유: 지금 도메인 생성자는 검증과 기본값(`pendingQuantity = 0` 같은 것)을 담고 있다. 모든 필드를 바깥에서 받는 생성자는 도메인의 불변식을 바깥으로 흘린다.
- **Lombok 없이 지낸다**: 손수 getter와 생성자를 쓴다.
  - 버린 이유: 애그리거트 셋과 결제 시도를 포함해 여섯 클래스에 같은 모양의 보일러플레이트가 반복되고, 앞으로 도메인이 커질 때마다 늘어난다. 보일러플레이트가 핵심 로직을 가리는 비용이 Lombok을 들이는 비용(IDE 플러그인 필요, 새 라이브러리)보다 크다.
