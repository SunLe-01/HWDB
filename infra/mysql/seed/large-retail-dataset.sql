USE dbgpt_retail_analytics;

SET SESSION time_zone = '+00:00';
SET SESSION sql_safe_updates = 0;

SET @seed_customer_count = 200000;
SET @seed_product_count = 50000;
SET @seed_category_count = 200;
SET @seed_supplier_count = 1000;
SET @seed_order_count = 1000000;
SET @seed_item_count = @seed_order_count * 3;

CREATE TEMPORARY TABLE seed_digits (
    digit TINYINT UNSIGNED NOT NULL PRIMARY KEY
) ENGINE=MEMORY;

INSERT INTO seed_digits (digit)
VALUES (0), (1), (2), (3), (4), (5), (6), (7), (8), (9);

CREATE TEMPORARY TABLE seed_digits_1 LIKE seed_digits;
CREATE TEMPORARY TABLE seed_digits_2 LIKE seed_digits;
CREATE TEMPORARY TABLE seed_digits_3 LIKE seed_digits;
CREATE TEMPORARY TABLE seed_digits_4 LIKE seed_digits;
CREATE TEMPORARY TABLE seed_digits_5 LIKE seed_digits;

INSERT INTO seed_digits_1 SELECT digit FROM seed_digits;
INSERT INTO seed_digits_2 SELECT digit FROM seed_digits;
INSERT INTO seed_digits_3 SELECT digit FROM seed_digits;
INSERT INTO seed_digits_4 SELECT digit FROM seed_digits;
INSERT INTO seed_digits_5 SELECT digit FROM seed_digits;

CREATE TEMPORARY TABLE seed_numbers (
    n INT UNSIGNED NOT NULL PRIMARY KEY
) ENGINE=InnoDB;

INSERT INTO seed_numbers (n)
SELECT
    1
    + d0.digit
    + d1.digit * 10
    + d2.digit * 100
    + d3.digit * 1000
    + d4.digit * 10000
    + d5.digit * 100000
FROM seed_digits d0
CROSS JOIN seed_digits_1 d1
CROSS JOIN seed_digits_2 d2
CROSS JOIN seed_digits_3 d3
CROSS JOIN seed_digits_4 d4
CROSS JOIN seed_digits_5 d5
WHERE
    d0.digit
    + d1.digit * 10
    + d2.digit * 100
    + d3.digit * 1000
    + d4.digit * 10000
    + d5.digit * 100000 < @seed_order_count;

CREATE TEMPORARY TABLE seed_region_map (
    sequence_number TINYINT UNSIGNED NOT NULL PRIMARY KEY,
    region_id BIGINT NOT NULL UNIQUE
) ENGINE=MEMORY;

INSERT INTO seed_region_map (sequence_number, region_id)
VALUES
    (1, 1), (2, 2), (3, 3), (4, 104), (5, 105),
    (6, 106), (7, 107), (8, 108), (9, 109), (10, 110),
    (11, 111), (12, 112), (13, 113), (14, 114), (15, 115),
    (16, 116), (17, 117), (18, 118), (19, 119), (20, 120);

CREATE TEMPORARY TABLE seed_line_numbers (
    line_number TINYINT UNSIGNED NOT NULL PRIMARY KEY
) ENGINE=MEMORY;

INSERT INTO seed_line_numbers (line_number)
VALUES (1), (2), (3);

INSERT IGNORE INTO regions (region_id, region_code)
VALUES
    (104, 'WEST'),
    (105, 'CENTRAL'),
    (106, 'NORTHEAST'),
    (107, 'NORTHWEST'),
    (108, 'SOUTHWEST'),
    (109, 'SOUTHEAST'),
    (110, 'BEIJING'),
    (111, 'SHANGHAI'),
    (112, 'GUANGDONG'),
    (113, 'JIANGSU'),
    (114, 'ZHEJIANG'),
    (115, 'SHANDONG'),
    (116, 'SICHUAN'),
    (117, 'HUBEI'),
    (118, 'HUNAN'),
    (119, 'FUJIAN'),
    (120, 'ANHUI');

SELECT 'seed.regions' AS phase, COUNT(*) AS row_count FROM regions;

INSERT IGNORE INTO product_categories (category_id, category_name)
SELECT
    1000 + n,
    CONCAT('Category-', LPAD(n, 3, '0'))
FROM seed_numbers
WHERE n <= @seed_category_count;

SELECT 'seed.product_categories' AS phase, COUNT(*) AS row_count
FROM product_categories;

INSERT IGNORE INTO suppliers (supplier_id, supplier_name)
SELECT
    10000 + n,
    CONCAT('Supplier-', LPAD(n, 4, '0'))
FROM seed_numbers
WHERE n <= @seed_supplier_count;

SELECT 'seed.suppliers' AS phase, COUNT(*) AS row_count FROM suppliers;

INSERT IGNORE INTO products (
    product_id,
    category_id,
    supplier_id,
    product_name,
    unit_cost
)
SELECT
    1000000 + n,
    1001 + MOD(n - 1, @seed_category_count),
    10001 + MOD(n - 1, @seed_supplier_count),
    CONCAT('Product-', LPAD(n, 6, '0')),
    CAST(ROUND(5 + MOD(n * 37, 4500) / 100, 2) AS DECIMAL(18, 2))
FROM seed_numbers
WHERE n <= @seed_product_count;

SELECT 'seed.products' AS phase, COUNT(*) AS row_count FROM products;

INSERT IGNORE INTO customers (
    customer_id,
    region_id,
    customer_tier
)
SELECT
    1000000 + numbers.n,
    region_map.region_id,
    CASE
        WHEN MOD(numbers.n, 100) < 55 THEN 'STANDARD'
        WHEN MOD(numbers.n, 100) < 80 THEN 'SILVER'
        WHEN MOD(numbers.n, 100) < 95 THEN 'GOLD'
        ELSE 'PLATINUM'
    END
FROM seed_numbers numbers
JOIN seed_region_map region_map
  ON region_map.sequence_number = 1 + MOD(numbers.n - 1, 20)
WHERE numbers.n <= @seed_customer_count;

SELECT 'seed.customers' AS phase, COUNT(*) AS row_count FROM customers;

INSERT IGNORE INTO sales_orders (
    order_id,
    customer_id,
    ordered_at,
    grand_total
)
SELECT
    10000000 + n,
    1000001 + MOD(n * 7919, @seed_customer_count),
    TIMESTAMPADD(
        SECOND,
        MOD(n * 863, 86400),
        TIMESTAMPADD(
            DAY,
            MOD(n * 37, 942),
            TIMESTAMP('2024-01-01 00:00:00')
        )
    ),
    CAST(
        ROUND(500 + MOD(n * 104729, 200000) / 100, 2)
        AS DECIMAL(18, 2)
    )
FROM seed_numbers
WHERE n <= @seed_order_count;

SELECT 'seed.sales_orders' AS phase, COUNT(*) AS row_count FROM sales_orders;

INSERT IGNORE INTO sales_order_items (
    order_item_id,
    order_id,
    product_id,
    quantity,
    line_subtotal
)
SELECT
    100000000 + (priced.n - 1) * 3 + priced.line_number,
    10000000 + priced.n,
    1000001 + MOD(
        priced.n * 97 + priced.line_number * 997,
        @seed_product_count
    ),
    1 + MOD(priced.n + priced.line_number, 3),
    CAST(
        CASE priced.line_number
            WHEN 1 THEN ROUND(priced.grand_total * 0.30, 2)
            WHEN 2 THEN ROUND(priced.grand_total * 0.35, 2)
            ELSE ROUND(
                priced.grand_total
                - ROUND(priced.grand_total * 0.30, 2)
                - ROUND(priced.grand_total * 0.35, 2),
                2
            )
        END
        AS DECIMAL(18, 2)
    )
FROM (
    SELECT
        numbers.n,
        item_lines.line_number,
        CAST(
            ROUND(500 + MOD(numbers.n * 104729, 200000) / 100, 2)
            AS DECIMAL(18, 2)
        ) AS grand_total
    FROM seed_numbers numbers
    CROSS JOIN seed_line_numbers item_lines
    WHERE numbers.n <= @seed_order_count
) priced;

SELECT 'seed.sales_order_items' AS phase, COUNT(*) AS row_count
FROM sales_order_items;

INSERT IGNORE INTO order_returns (
    return_id,
    order_id,
    refund_amount
)
SELECT
    20000000 + numbers.n,
    10000000 + numbers.n,
    CAST(
        ROUND(
            orders.grand_total * (0.10 + MOD(numbers.n, 21) / 100),
            2
        )
        AS DECIMAL(18, 2)
    )
FROM seed_numbers numbers
JOIN sales_orders orders
  ON orders.order_id = 10000000 + numbers.n
WHERE
    numbers.n <= @seed_order_count
    AND MOD(numbers.n, 12) = 0;

SELECT 'seed.order_returns' AS phase, COUNT(*) AS row_count
FROM order_returns;

SELECT COUNT(*) INTO @index_exists
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'sales_orders'
  AND index_name = 'ix_sales_orders_ordered_at';
SET @index_ddl = IF(
    @index_exists = 0,
    'CREATE INDEX ix_sales_orders_ordered_at ON sales_orders (ordered_at)',
    'SELECT 1'
);
PREPARE index_statement FROM @index_ddl;
EXECUTE index_statement;
DEALLOCATE PREPARE index_statement;

SELECT COUNT(*) INTO @index_exists
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'sales_orders'
  AND index_name = 'ix_sales_orders_customer_date';
SET @index_ddl = IF(
    @index_exists = 0,
    'CREATE INDEX ix_sales_orders_customer_date ON sales_orders (customer_id, ordered_at)',
    'SELECT 1'
);
PREPARE index_statement FROM @index_ddl;
EXECUTE index_statement;
DEALLOCATE PREPARE index_statement;

SELECT COUNT(*) INTO @index_exists
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'customers'
  AND index_name = 'ix_customers_region_tier';
SET @index_ddl = IF(
    @index_exists = 0,
    'CREATE INDEX ix_customers_region_tier ON customers (region_id, customer_tier)',
    'SELECT 1'
);
PREPARE index_statement FROM @index_ddl;
EXECUTE index_statement;
DEALLOCATE PREPARE index_statement;

SELECT COUNT(*) INTO @index_exists
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'sales_order_items'
  AND index_name = 'ix_sales_order_items_order_product';
SET @index_ddl = IF(
    @index_exists = 0,
    'CREATE INDEX ix_sales_order_items_order_product ON sales_order_items (order_id, product_id)',
    'SELECT 1'
);
PREPARE index_statement FROM @index_ddl;
EXECUTE index_statement;
DEALLOCATE PREPARE index_statement;

SELECT COUNT(*) INTO @index_exists
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name = 'order_returns'
  AND index_name = 'ix_order_returns_order_amount';
SET @index_ddl = IF(
    @index_exists = 0,
    'CREATE INDEX ix_order_returns_order_amount ON order_returns (order_id, refund_amount)',
    'SELECT 1'
);
PREPARE index_statement FROM @index_ddl;
EXECUTE index_statement;
DEALLOCATE PREPARE index_statement;

ANALYZE TABLE
    regions,
    customers,
    sales_orders,
    sales_order_items,
    product_categories,
    suppliers,
    products,
    order_returns;

SELECT
    'seed.completed' AS phase,
    (SELECT COUNT(*) FROM customers) AS customers,
    (SELECT COUNT(*) FROM products) AS products,
    (SELECT COUNT(*) FROM sales_orders) AS sales_orders,
    (SELECT COUNT(*) FROM sales_order_items) AS sales_order_items,
    (SELECT COUNT(*) FROM order_returns) AS order_returns,
    (SELECT MIN(ordered_at) FROM sales_orders) AS first_order_at,
    (SELECT MAX(ordered_at) FROM sales_orders) AS last_order_at;
