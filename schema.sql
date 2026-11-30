-- GrabIt relational schema (MySQL / PostgreSQL / SQLite compatible).
--
-- The bundled app stores the same information in plain text files (data/orders.db and
-- data/menu_stock.db) so it runs with nothing installed. If your course wants a real SQL
-- database, create these tables and write a JdbcDatabase class that implements
-- com.grabit.db.Database - no other class has to change.

CREATE TABLE menu_item (
    id            VARCHAR(8)   PRIMARY KEY,           -- M01, S02, B01 ...
    name          VARCHAR(60)  NOT NULL,
    category      VARCHAR(20)  NOT NULL,               -- Meals, Snacks, Beverages, Desserts
    price         DECIMAL(8,2) NOT NULL CHECK (price > 0),
    prep_minutes  INT          NOT NULL,
    daily_stock   INT          NOT NULL
);

-- which weekdays a dish is cooked on (the "daily menu")
CREATE TABLE menu_day (
    item_id  VARCHAR(8) NOT NULL REFERENCES menu_item(id),
    weekday  INT        NOT NULL CHECK (weekday BETWEEN 1 AND 7),   -- 1 = Monday
    PRIMARY KEY (item_id, weekday)
);

-- portions left on a given day
CREATE TABLE stock_level (
    item_id   VARCHAR(8) NOT NULL REFERENCES menu_item(id),
    day       DATE       NOT NULL,
    remaining INT        NOT NULL CHECK (remaining >= 0),
    PRIMARY KEY (item_id, day)
);

CREATE TABLE customer_order (
    token         VARCHAR(10) PRIMARY KEY,             -- GB-101
    student_name  VARCHAR(30) NOT NULL,
    status        VARCHAR(10) NOT NULL
                  CHECK (status IN ('PLACED','PREPARING','READY','COLLECTED','CANCELLED')),
    placed_at     TIMESTAMP   NOT NULL,
    started_at    TIMESTAMP,
    ready_at      TIMESTAMP,
    collected_at  TIMESTAMP,
    pay_method    VARCHAR(10)  NOT NULL DEFAULT 'COUNTER'
                  CHECK (pay_method IN ('UPI','CARD','WALLET','COUNTER')),
    pay_status    VARCHAR(16)  NOT NULL DEFAULT 'PAY_AT_COUNTER'
                  CHECK (pay_status IN ('PAID','PAY_AT_COUNTER')),
    pay_ref       VARCHAR(16),                         -- receipt like PAY-7K2QX9; card numbers are never stored
    promo_code    VARCHAR(14),
    discount      DECIMAL(8,2) NOT NULL DEFAULT 0
);

CREATE TABLE order_line (
    token         VARCHAR(10)  NOT NULL REFERENCES customer_order(token),
    item_id       VARCHAR(8)   NOT NULL REFERENCES menu_item(id),
    item_name     VARCHAR(60)  NOT NULL,               -- snapshot, history never changes
    category      VARCHAR(20)  NOT NULL,
    unit_price    DECIMAL(8,2) NOT NULL,
    qty           INT          NOT NULL CHECK (qty BETWEEN 1 AND 10),
    prep_minutes  INT          NOT NULL,
    PRIMARY KEY (token, item_id)
);

CREATE INDEX idx_order_status ON customer_order(status);
CREATE INDEX idx_order_placed ON customer_order(placed_at);

-- Example: the "daily sales" dashboard as SQL
-- SELECT category, SUM(unit_price * qty) AS revenue, SUM(qty) AS items
--   FROM order_line l JOIN customer_order o ON o.token = l.token
--  WHERE o.status <> 'CANCELLED' AND DATE(o.placed_at) = CURRENT_DATE
--  GROUP BY category;
