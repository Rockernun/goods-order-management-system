-- 작업 4: 영속성 어댑터의 스키마 (ADR-0017).
-- orm.xml의 매핑과 1:1로 맞춘다. 이름이 어긋나면 컨텍스트가 뜰 때 실패하고,
-- 스모크 테스트가 그 실패를 잡는다(ADR-0018 결과 절).

CREATE TABLE limited_sale (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    product_sku         VARCHAR(100) NOT NULL,
    product_name        VARCHAR(255) NOT NULL,
    sale_price          BIGINT       NOT NULL,
    sale_start_at       DATETIME(6)  NOT NULL,
    allocated_quantity  INT          NOT NULL,
    pending_quantity    INT          NOT NULL DEFAULT 0,
    confirmed_quantity  INT          NOT NULL DEFAULT 0,
    purchase_limit      INT          NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT chk_limited_sale_quantities
        CHECK (pending_quantity >= 0
           AND confirmed_quantity >= 0
           AND pending_quantity + confirmed_quantity <= allocated_quantity)
) ENGINE = InnoDB;

CREATE TABLE buyer_purchase (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    limited_sale_id     BIGINT       NOT NULL,
    buyer_id            VARCHAR(64)  NOT NULL,
    pending_quantity    INT          NOT NULL DEFAULT 0,
    confirmed_quantity  INT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    CONSTRAINT uq_buyer_purchase_sale_buyer UNIQUE (limited_sale_id, buyer_id),
    CONSTRAINT chk_buyer_purchase_quantities
        CHECK (pending_quantity >= 0 AND confirmed_quantity >= 0)
) ENGINE = InnoDB;

CREATE TABLE orders (
    id                  BIGINT        NOT NULL AUTO_INCREMENT,
    version             BIGINT        NOT NULL DEFAULT 0,
    buyer_id            VARCHAR(64)   NOT NULL,
    limited_sale_id     BIGINT        NOT NULL,
    order_quantity      INT           NOT NULL,
    sale_price_at_order BIGINT        NOT NULL,
    status              VARCHAR(32)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT chk_orders_quantity CHECK (order_quantity >= 1)
) ENGINE = InnoDB;

CREATE INDEX idx_orders_buyer_id ON orders (buyer_id);
CREATE INDEX idx_orders_limited_sale_id ON orders (limited_sale_id);

CREATE TABLE payment_attempt (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    order_id           BIGINT       NOT NULL,
    payment_amount     BIGINT       NOT NULL,
    status             VARCHAR(32)  NOT NULL,
    pg_transaction_id  VARCHAR(100) NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_payment_attempt_order FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE CASCADE,
    CONSTRAINT uq_payment_attempt_pg_transaction_id UNIQUE (pg_transaction_id)
) ENGINE = InnoDB;

CREATE INDEX idx_payment_attempt_order_id ON payment_attempt (order_id);
