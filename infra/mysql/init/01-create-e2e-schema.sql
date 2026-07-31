CREATE DATABASE IF NOT EXISTS dbgpt_retail_analytics;
USE dbgpt_retail_analytics;

CREATE TABLE regions (
    region_id BIGINT PRIMARY KEY,
    region_code VARCHAR(32) NOT NULL UNIQUE
);

CREATE TABLE customers (
    customer_id BIGINT PRIMARY KEY,
    region_id BIGINT NOT NULL,
    customer_tier VARCHAR(32) NOT NULL,
    CONSTRAINT fk_customers_region FOREIGN KEY (region_id) REFERENCES regions(region_id)
);

CREATE TABLE sales_orders (
    order_id BIGINT PRIMARY KEY,
    customer_id BIGINT NOT NULL,
    ordered_at TIMESTAMP NOT NULL,
    grand_total DECIMAL(18, 2) NOT NULL,
    CONSTRAINT fk_orders_customer FOREIGN KEY (customer_id) REFERENCES customers(customer_id)
);

CREATE TABLE sales_order_items (
    order_item_id BIGINT PRIMARY KEY,
    order_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    quantity INTEGER NOT NULL,
    line_subtotal DECIMAL(18, 2) NOT NULL,
    CONSTRAINT fk_items_order FOREIGN KEY (order_id) REFERENCES sales_orders(order_id)
);

CREATE TABLE product_categories (
    category_id BIGINT PRIMARY KEY,
    category_name VARCHAR(128) NOT NULL
);

CREATE TABLE suppliers (
    supplier_id BIGINT PRIMARY KEY,
    supplier_name VARCHAR(128) NOT NULL
);

CREATE TABLE products (
    product_id BIGINT PRIMARY KEY,
    category_id BIGINT NOT NULL,
    supplier_id BIGINT NOT NULL,
    product_name VARCHAR(128) NOT NULL,
    unit_cost DECIMAL(18, 2) NOT NULL,
    CONSTRAINT fk_products_category FOREIGN KEY (category_id) REFERENCES product_categories(category_id),
    CONSTRAINT fk_products_supplier FOREIGN KEY (supplier_id) REFERENCES suppliers(supplier_id)
);

CREATE TABLE order_returns (
    return_id BIGINT PRIMARY KEY,
    order_id BIGINT NOT NULL,
    refund_amount DECIMAL(18, 2) NOT NULL,
    CONSTRAINT fk_returns_order FOREIGN KEY (order_id) REFERENCES sales_orders(order_id)
);

INSERT INTO regions (region_id, region_code) VALUES
    (1, 'EAST'), (2, 'SOUTH'), (3, 'NORTH');
INSERT INTO customers (customer_id, region_id, customer_tier) VALUES
    (101, 1, 'GOLD'), (102, 2, 'SILVER'), (103, 3, 'BRONZE');
INSERT INTO product_categories (category_id, category_name) VALUES
    (10, 'Office'), (20, 'Technology');
INSERT INTO suppliers (supplier_id, supplier_name) VALUES
    (1001, 'Synthetic Supplier A'), (1002, 'Synthetic Supplier B');
INSERT INTO products (product_id, category_id, supplier_id, product_name, unit_cost) VALUES
    (10001, 10, 1001, 'Synthetic Notebook', 8.00),
    (10002, 20, 1002, 'Synthetic Monitor', 120.00);
INSERT INTO sales_orders (order_id, customer_id, ordered_at, grand_total) VALUES
    (100001, 101, '2026-01-05 08:00:00', 150.00),
    (100002, 102, '2026-01-10 09:00:00', 280.00),
    (100003, 103, '2026-01-15 10:00:00', 90.00);
INSERT INTO sales_order_items (order_item_id, order_id, product_id, quantity, line_subtotal) VALUES
    (1, 100001, 10001, 10, 150.00),
    (2, 100002, 10002, 2, 280.00),
    (3, 100003, 10001, 6, 90.00);
INSERT INTO order_returns (return_id, order_id, refund_amount) VALUES
    (1, 100002, 20.00);
