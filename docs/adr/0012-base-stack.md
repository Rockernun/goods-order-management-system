# ADR-0012. 기반 스택은 Java, Spring Boot, Spring Data JPA, Gradle, MySQL이다

`docs/adr/0012-base-stack.md` · 상태: 채택 · 2026-12-17 · 근거: 결정 11 · 고침: 2026-12-17 (버전 채움)

## 맥락

- 새로 배울 것은 스택이 아니라 문제다. 기반은 익숙한 것으로 둔다.
- WMS는 Spring Boot, JPA, MySQL로 만들었다.

## 결정

- Java, Spring Boot, Spring Data JPA, Gradle, MySQL을 쓴다.
- 버전은 프로젝트 뼈대를 만들 때(Plan 01 작업 1) 그때의 안정 버전으로 정하고 이 ADR에 적는다.
- 버전 (Plan 01 작업 1에서 채움, 2026-12-17):
    - Java: 21 (LTS, Temurin)
    - Spring Boot: 4.2.0
    - Gradle: 9.9.4 (Kotlin DSL, `build.gradle.kts`)
    - MySQL: 8.4 (LTS)

## 결과

- WMS에서 쌓은 경험(트랜잭션, 락, 배치)을 그대로 쓴다.
- 새 기술은 기술 도입 배치(결정 9)대로 슬라이스마다 들인다.

## 버린 대안

- Kotlin과 Spring Boot: 새 언어를 배우는 부담이 문제를 배우는 일과 겹친다.
