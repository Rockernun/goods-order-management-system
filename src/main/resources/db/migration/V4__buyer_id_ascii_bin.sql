-- 작업 5 리뷰 #6 반영: buyer_id 컬럼을 ascii_bin collation으로 바꾼다.
-- MySQL 8의 기본 collation(utf8mb4_0900_ai_ci)은 'buyer-1'과 'BUYER-1'을 같은 키로 본다.
-- Testcontainers 환경에서는 우연히 case-sensitive로 돌고 있었지만, 운영에서도 보장하려면
-- 스키마에 명시해야 한다. ascii가 BuyerId의 형식(^[A-Za-z0-9-]{1,64}$)과도 일치한다.

ALTER TABLE buyer_purchase
    MODIFY buyer_id VARCHAR(64)
        CHARACTER SET ascii
        COLLATE ascii_bin
        NOT NULL;

ALTER TABLE orders
    MODIFY buyer_id VARCHAR(64)
        CHARACTER SET ascii
        COLLATE ascii_bin
        NOT NULL;
