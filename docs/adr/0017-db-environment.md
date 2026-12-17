# ADR-0017. 스키마는 Flyway로 만들고, 테스트는 Testcontainers의 MySQL에서 돌린다

`docs/adr/0017-db-environment.md` · 상태: 제안 · 2026-12-17 · 근거: AI 제안

## 맥락

- R1, R2, R7은 MySQL(InnoDB)의 잠금과 조건부 UPDATE에 기댄다.
- 메모리 DB(H2)는 MySQL과 잠금 방식이 다르다. 동시 테스트가 H2에서 통과해도 MySQL에서 맞다는 보장이 없다.
- 슬라이스 5에서 배포한다. 스키마는 어느 환경에서나 같은 순서로 만들어져야 한다.

## 결정

- 통합 테스트와 동시 테스트는 Testcontainers로 띄운 MySQL에서 돌린다.
- 로컬 개발은 Docker Compose로 MySQL을 띄운다.
- 스키마와 시작 데이터는 Flyway 마이그레이션으로 만든다. JPA가 스키마를 만들게 하지 않는다.

## 결과

- 테스트가 운영과 같은 DB에서 돈다. 대신 테스트가 느려진다.
- 테스트를 돌리려면 Docker가 있어야 한다.

## 버린 대안

- H2: 빠르지만 잠금 방식이 MySQL과 다르다.
- JPA의 스키마 자동 생성: 편하지만, 스키마가 어떻게 바뀌어 왔는지 기록이 남지 않는다.
