package com.rockernun.goodsorder.adapter.persistence;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.mysql.MySQLContainer;

/**
 * 어댑터 통합 테스트의 공통 베이스. JVM 레벨 싱글턴 컨테이너를 모든 서브클래스가 공유한다.
 * static initializer에서 start()를 한 번만 부르고 JVM이 끝날 때까지 유지한다 — 테스트 클래스마다
 * 새 컨테이너가 뜨지 않는다(ADR-0017).
 */
@SpringBootTest
public abstract class PersistenceAdapterTest {

    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");

    static {
        MYSQL.start();
    }
}
