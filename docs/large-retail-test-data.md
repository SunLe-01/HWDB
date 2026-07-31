# Large Retail Test Data

The default Compose database intentionally contains only a small deterministic E2E fixture.
Use the explicit large-data seed when testing query performance, grouping, filtering, cache
behavior, cancellation, and result limits.

## Load

Start the HuaweiDB Compose stack, then run:

~~~powershell
.\scripts\seed-large-retail-data.ps1
~~~

The script supports both native Docker and the configured WSL Docker runtime. It discovers the
running Compose MySQL container, copies the SQL into the container, loads it with the container's
existing root credential, and prints verified row counts. No credential is printed.

The seed is idempotent. Deterministic high ID ranges and INSERT IGNORE allow an interrupted load to
be rerun without duplicating logical records. The original E2E rows remain in place.

## Target scale

| Entity | Added rows |
|---|---:|
| Regions | 17, producing 20 total |
| Product categories | 200 |
| Suppliers | 1,000 |
| Products | 50,000 |
| Customers | 200,000 |
| Sales orders | 1,000,000 |
| Sales order items | 3,000,000 |
| Order returns | 83,333 |
| Total additions | 4,334,550 |

Orders cover 2024-01-01 through 2026-07-30. Customer tiers use the published semantic enum values:
STANDARD, SILVER, GOLD, and PLATINUM. Customers and orders are distributed deterministically across
20 regions. Every generated order has three items whose subtotals add to the order total. Roughly
one in twelve orders has a refund between 10 and 30 percent of its order total.

## HuaweiDB integration

The data is inserted into the existing dbgpt_retail_analytics database and existing tables:

- regions
- customers
- sales_orders
- sales_order_items
- product_categories
- suppliers
- products
- order_returns

These objects are already represented by retail-sales-v1 and already allowed by Query Proxy. No
Server or Query Proxy endpoint change is required. The running Query Proxy continues to connect as
huaweidb_query_ro and can read the new rows immediately.

The seed adds indexes for the primary query paths:

- sales_orders.ordered_at
- sales_orders(customer_id, ordered_at)
- customers(region_id, customer_tier)
- sales_order_items(order_id, product_id)
- order_returns(order_id, refund_amount)

It runs ANALYZE TABLE after loading so MySQL can choose plans using current cardinalities.

## Recommended questions

Use exact semantic IDs while the model-to-asset mapping remains strict:

~~~text
Use semantic model retail-sales-v1 and domain retail_sales.
Query only metric:sales_amount and metric:order_count.
Group only by dimension:order_date at MONTH granularity.
Use dimension:order_date as the time field from 2024-01-01 through 2026-07-30
in Asia/Shanghai. Do not add filters or invented assets. Return at most 100 rows.
~~~

~~~text
Use semantic model retail-sales-v1 and domain retail_sales.
Query only metric:sales_amount.
Group only by dimension:customer_region and dimension:order_date at MONTH granularity.
Use dimension:order_date as the time field from 2025-01-01 through 2025-12-31
in Asia/Shanghai. Do not add filters or invented assets. Return at most 500 rows.
~~~

## Verification

The exact table counts can be checked without changing data:

~~~sql
SELECT COUNT(*) FROM customers;
SELECT COUNT(*) FROM products;
SELECT COUNT(*) FROM sales_orders;
SELECT COUNT(*) FROM sales_order_items;
SELECT COUNT(*) FROM order_returns;
SELECT MIN(ordered_at), MAX(ordered_at) FROM sales_orders;
~~~

The generated ID ranges are:

| Entity | Generated ID range |
|---|---|
| Customers | 1,000,001 through 1,200,000 |
| Products | 1,000,001 through 1,050,000 |
| Orders | 10,000,001 through 11,000,000 |
| Order items | 100,000,001 through 103,000,000 |
| Returns | 20,000,012 through 20,999,996, multiples of 12 |
