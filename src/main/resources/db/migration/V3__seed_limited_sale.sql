-- 작업 4: 한정 판매의 시작 데이터 (Plan 01 "AI가 고른 곳" 6, Spec 01 전제).
-- 판매 할당량 100개, 구매 한도 1개, 판매 가격 30,000원.
-- 판매 시작 시각은 지난 시각으로 둔다(Plan 01 "AI가 고른 곳" 6).

INSERT INTO limited_sale (
    product_sku,
    product_name,
    sale_price,
    sale_start_at,
    allocated_quantity,
    pending_quantity,
    confirmed_quantity,
    purchase_limit
) VALUES (
    'SKU-001',
    'Limited Goods',
    30000,
    '2020-01-01 00:00:00.000000',
    100,
    0,
    0,
    1
);
