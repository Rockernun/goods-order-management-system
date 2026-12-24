# ADR-0020. 애플리케이션 포트는 provided와 required로 나누고, 유스케이스 인터페이스는 동사구로 이름 짓는다

`docs/adr/0020-port-structure-and-usecase-naming.md` · 상태: 채택 · 2026-12-24 · 근거: 나, 2026-12-24

## 맥락

- ADR-0007이 헥사고날 아키텍처를 결정했고 "포트"를 세 줄로 적었지만, **포트의 방향**(provided vs required)을 구분하지 않았다. 작업 5에서 유스케이스 포트가 처음 생기고 여러 포트가 자리 잡기 시작한다. 지금 패턴을 못 박지 않으면 작업 6(결제), 작업 7(출고 요청)의 포트들이 각자 다른 결로 들어설 수 있다.
- Cockburn의 원 용어(1차 포트 = driving = provided, 2차 포트 = driven = required)가 **방향성**을 분명히 한다. "포트"라고만 부르면 그걸 **누가 부르고 누가 구현하는가**를 매번 다시 생각해야 한다.
- 유스케이스 인터페이스 이름 관습(`~UseCase`)은 **기술 용어**다. "이 인터페이스가 뭘 하는가"를 바로 말해 주지 않는다. "주문하기" 유스케이스를 `PlaceOrderUseCase`로 부르면 `UseCase` 접미사가 의미를 뒤덮는다.
- 지금까지 ADR-0018이 도메인 레이어의 매핑을, ADR-0019가 Lombok 범위를 결정했지만, **애플리케이션 레이어의 구조**를 정하는 결정이 없었다.

## 결정

- 애플리케이션 포트를 두 방향으로 분리한다:
  - **provided** (Primary / Driving / Inbound): 애플리케이션이 외부 액터(HTTP 컨트롤러, 스케줄러, CLI 등)에게 **제공**하는 인터페이스. 유스케이스가 여기 산다.
  - **required** (Secondary / Driven / Outbound): 애플리케이션이 외부 시스템에 **요구**하는 인터페이스. 어댑터가 구현한다. 저장소, PG, WMS가 여기 산다.
- 패키지 구조:

  ```
  application/{aggregate}/
  ├── {UseCaseName}Service.java        ← 유스케이스 구현 (@Service)
  ├── {ExceptionName}.java              ← 애플리케이션 거부 예외
  └── port/
      ├── provided/
      │   └── {VerbPhrase}.java         ← 유스케이스 인터페이스
      └── required/
          └── {EntityName}Store.java    ← 저장소 포트
  ```

- 유스케이스 인터페이스 이름 관습:
  - **이름**은 동사구(명령형). 예: `PlaceOrder`, `ApplyPayment`, `RequestOutbound`. `~UseCase` 접미사를 쓰지 않는다.
  - **메서드**는 짧은 동사. 예: `place`, `apply`, `request`. 클래스 이름이 이미 "무엇을" 말하므로 메서드는 "어떻게"의 **동작**만 짚는다.
  - **구현 클래스**는 `{VerbPhrase}Service`. 예: `PlaceOrderService`. `@Service` 애너테이션이 붙는다.
- 어댑터는 required 포트를 구현하며 `adapter/{persistence,web,...}/`에 둔다. provided 포트를 호출하는 쪽(컨트롤러 등)도 어댑터의 일부다.

## 결과

- 작업 5가 첫 자리: `PlaceOrder.place(BuyerId, int)` 인터페이스 + `PlaceOrderService` 구현. `OrderStore`, `LimitedSaleStore`, `BuyerPurchaseStore`는 required.
- 작업 6은 결제 유스케이스를 같은 패턴으로. 작업 7은 출고 요청을 같은 패턴으로.
- ArchUnit의 "application은 adapter를 모른다" 규칙은 그대로 유지. required 포트가 추상화 역할을 맡는다.
- `application/{aggregate}/port/`로 이동하는 포트 인터페이스가 늘어나도 **디렉토리 두 개(provided, required)로 방향이 즉시 보인다**.
- 유스케이스 이름이 Plan 01의 어휘와 바로 매칭된다. "주문하기 API" → `PlaceOrder`, "결제하기 API" → `ApplyPayment` 또는 유사.

## 버린 대안

- **포트를 한 디렉토리에 몰아둔다** (`application/{aggregate}/port/`): 방향이 흐려진다. 리뷰에서 "이 포트가 provided인가 required인가"를 매번 다시 추적해야 한다. 포트 하나 추가할 때마다 결정이 산발적으로 쌓인다.
- **`~UseCase` 접미사**: 헥사고날 교과서에서 흔히 보이지만 "그 유스케이스가 뭘 하는지"가 접미사에 가려진다. "PlaceOrderUseCase.execute"는 "주문하기 유스케이스를 실행한다"로 두 번 치환해 읽어야 한다. 직관적이지 않다.
- **`~Handler` 접미사 + Command record**: CQRS 결로 받아들여질 수 있고 이 저장소의 범위에서는 ceremony가 과하다. 입력 필드가 두 개 수준이면 별도 Command record의 가치가 크지 않다.
- **인터페이스를 `~Service`로, 구현을 `~ServiceImpl`로**: 자바 커뮤니티에서 흔하지만 `~Impl` 접미사가 "구현이 하나뿐"을 전제한다. 유스케이스가 늘어날 때 애매해진다.
- **메서드 이름을 `invoke`나 `execute`로**: 공통 어휘(Supplier.get, Runnable.run 결)가 되지만 "무엇을 하는가"가 덜 드러난다. 동사구 인터페이스 이름 + 짧은 동사 메서드가 더 자연스럽게 읽힌다.
