-- GrabIt relational schema (SQLite and MySQL compatible).
--
-- This is exactly what com.grabit.db.Schema creates when the app starts (a self-test checks that
-- the two stay in sync). Run it by hand if you want to inspect the database in another tool.
--
--   menu_item 1---* menu_day            which weekdays a dish is cooked
--   menu_item 1---* stock_level         portions left per day
--   customer_order 1---* order_line     what was ordered (name and price copied at order time)
--   customer_order 1---0..1 feedback    star rating after collecting

CREATE TABLE IF NOT EXISTS menu_item (
    id           VARCHAR(8)    PRIMARY KEY,
    name         VARCHAR(60)   NOT NULL,
    category     VARCHAR(20)   NOT NULL,
    price        DECIMAL(8,2)  NOT NULL CHECK (price > 0),
    daily_stock  INT           NOT NULL CHECK (daily_stock >= 0),
    emoji        VARCHAR(16)   NOT NULL,
    description  VARCHAR(200)  NOT NULL,
    variant      INT           NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS menu_day (
    item_id  VARCHAR(8) NOT NULL,
    weekday  INT        NOT NULL CHECK (weekday BETWEEN 1 AND 7),
    PRIMARY KEY (item_id, weekday),
    FOREIGN KEY (item_id) REFERENCES menu_item(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS stock_level (
    item_id     VARCHAR(8) NOT NULL,
    stock_date  DATE       NOT NULL,
    remaining   INT        NOT NULL CHECK (remaining >= 0),
    PRIMARY KEY (item_id, stock_date),
    FOREIGN KEY (item_id) REFERENCES menu_item(id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS customer_order (
    token         VARCHAR(10)   PRIMARY KEY,
    student_name  VARCHAR(30)   NOT NULL,
    status        VARCHAR(10)   NOT NULL
                  CHECK (status IN ('PLACED','PREPARING','READY','COLLECTED','CANCELLED')),
    placed_at     BIGINT        NOT NULL,
    started_at    BIGINT        NOT NULL DEFAULT 0,
    ready_at      BIGINT        NOT NULL DEFAULT 0,
    collected_at  BIGINT        NOT NULL DEFAULT 0,
    pay_method    VARCHAR(10)   NOT NULL DEFAULT 'COUNTER'
                  CHECK (pay_method IN ('UPI','CARD','WALLET','COUNTER')),
    pay_status    VARCHAR(16)   NOT NULL DEFAULT 'PAY_AT_COUNTER'
                  CHECK (pay_status IN ('PAID','PAY_AT_COUNTER')),
    pay_ref       VARCHAR(16)   NOT NULL DEFAULT '',
    promo_code    VARCHAR(14)   NOT NULL DEFAULT '',
    discount      DECIMAL(8,2)  NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS order_line (
    token         VARCHAR(10)   NOT NULL,
    line_no       INT           NOT NULL,
    item_id       VARCHAR(8)    NOT NULL,
    item_name     VARCHAR(60)   NOT NULL,
    category      VARCHAR(20)   NOT NULL,
    unit_price    DECIMAL(8,2)  NOT NULL,
    qty           INT           NOT NULL CHECK (qty BETWEEN 1 AND 10),
    prep_minutes  INT           NOT NULL,
    PRIMARY KEY (token, line_no),
    FOREIGN KEY (token) REFERENCES customer_order(token) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS feedback (
    token         VARCHAR(10)   PRIMARY KEY,
    rating        INT           NOT NULL CHECK (rating BETWEEN 1 AND 5),
    comment_text  VARCHAR(200)  NOT NULL,
    created_at    BIGINT        NOT NULL,
    FOREIGN KEY (token) REFERENCES customer_order(token) ON DELETE CASCADE
);

CREATE INDEX idx_order_status ON customer_order(status);
CREATE INDEX idx_order_placed ON customer_order(placed_at);
CREATE INDEX idx_line_item ON order_line(item_id);

-- Example report: dish sales by section for the last 7 days
-- SELECT l.category, SUM(l.qty) AS portions, SUM(l.unit_price * l.qty) AS sales
--   FROM order_line l JOIN customer_order o ON o.token = l.token
--  WHERE o.status <> 'CANCELLED' AND o.placed_at >= ?   -- epoch milliseconds
--  GROUP BY l.category ORDER BY sales DESC;
