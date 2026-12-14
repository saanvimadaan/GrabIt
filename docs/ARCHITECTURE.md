# Architecture

## 1. The big picture

```
 Browser (HTML + JavaScript)                         Java process
 ┌─────────────────────────┐   HTTP + JSON    ┌───────────────────────────────────────────────┐
 │ index.html  app.js      │ ───────────────► │ web.WebServer  (REST API, static files)        │
 │ staff.js    style.css   │ ◄─────────────── │   │ validates input, maps exceptions to status │
 └─────────────────────────┘                  │   ▼                                            │
                                              │ service.*   MenuService  OrderService          │
   Counter display (#board)                   │             FeedbackService  AnalyticsService  │
   polls /api/board every 3 s                 │             AnnouncementService  StaffAuth     │
                                              │   │            ▲ events (OrderListener)        │
                                              │   │            │                               │
                                              │   │      KitchenService: cook threads          │
                                              │   ▼                                            │
                                              │ db.Database (interface)                        │
                                              │   ├─ JdbcDatabase ─► JDBC ─► SQLite / MySQL    │
                                              │   └─ FileDatabase ─► text files (fallback)     │
                                              │ io.*  CsvService ReceiptWriter BackupService   │
                                              └───────────────────────────────────────────────┘
```

**Layers and rules**
- `web` knows `service`; `service` knows `db` and `model`; `db` knows `model`. Nothing points upwards.
- Services only see the `Database` **interface**. `--storage file` swaps the whole persistence layer without touching a service.
- `SQLException` and `IOException` never leave the `db` / `io` packages: they become the unchecked `DatabaseException`.

## 2. Data flow: placing an order

1. Browser: `POST /api/orders` with name, items, payment.
2. `WebServer.placeOrder` parses JSON and validates the name and quantities (`Validator`).
3. `OrderService.place` (synchronized): looks up each dish in `MenuService`, **reserves stock** (`MenuItem.reserve`), applies the promo, charges the payment (`PaymentService`). If any step fails, stock already taken is given back (all-or-nothing).
4. The new `Order` goes into the waiting `PriorityQueue`; `notifyAll()` wakes a sleeping cook.
5. `persist(order)`: today's stock, then **one JDBC transaction**: `UPDATE customer_order ...`; if 0 rows changed, `INSERT` the order and a batch of `order_line` rows; commit (rollback on any error).
6. `OrderListener.PLACED` fires; `AnnouncementService` puts a message into its `BoundedBuffer`.
7. The JSON order (token, queue position, ETA) goes back; the browser shows the confirmation page and starts polling.

Later, a cook thread leaves `wait()`, takes the order (`STARTED` event), sleeps while it "cooks", marks it ready (`READY` event: the ticker and the counter display light up), and a student or staff member marks it collected.

## 3. Threads

| Thread | Count | Does | Ends when |
|---|---|---|---|
| `main` | 1 | wires everything, starts the server | after start-up |
| HTTP worker pool | 8 | one per request (JDK `HttpServer` executor) | server stops |
| `Cook-1..n` (daemon) | `--cooks` | `OrderService.takeNext()` (waits), cook, `finish()` | interrupted by `KitchenService.stop()` |
| `Announcer` (daemon) | 1 | `BoundedBuffer.take()`, keep latest 30, append to `logs/grabit.log` | interrupted by `AnnouncementService.stop()` |

Shared state and its protection:
- `OrderService` state (orders, queue): every method `synchronized` on the service; cooks `wait()` on the same monitor.
- `MenuItem.stock`: `synchronized` methods; the service lock is always taken **before** an item lock (one fixed order, so no deadlock).
- `MenuService` map: `synchronized` methods.
- `AnnouncementService.recent`: guarded by `this`; the buffer has its own monitor.
- Listener callbacks run while `OrderService` holds its lock, so they must not block: `AnnouncementService` therefore uses `offer()` (never waits) instead of `put()`.

## 4. Database design

```
 menu_item ──────< menu_day            weekdays a dish is cooked (1=Mon .. 7=Sun)
     │
     └──────────< stock_level          portions left, per dish per date

 customer_order ──────< order_line     name and price are COPIED at order time,
     │                                  so later menu edits never change history
     └───────────0..1 feedback         one star rating per collected order
```

| Table | Primary key | Notes |
|---|---|---|
| `menu_item` | `id` | `price > 0`, `daily_stock >= 0`, `variant` stores the subclass attribute (veg flag, spice level, hot flag) |
| `menu_day` | (`item_id`, `weekday`) | FK to `menu_item`, `ON DELETE CASCADE` |
| `stock_level` | (`item_id`, `stock_date`) | FK, cascade; a new day starts with full stock |
| `customer_order` | `token` | `status`, `pay_method`, `pay_status` restricted by `CHECK ... IN (...)`; times are epoch milliseconds |
| `order_line` | (`token`, `line_no`) | FK to `customer_order`, cascade; `qty BETWEEN 1 AND 10` |
| `feedback` | `token` | FK, cascade; `rating BETWEEN 1 AND 5` |

Design decisions worth explaining:
- **Normalised** (3NF): weekdays are rows in `menu_day`, not a comma-separated column; order lines are a child table.
- **Snapshot columns** in `order_line` (`item_name`, `unit_price`) are deliberate denormalisation: deleting or repricing a dish must not rewrite past bills.
- **Timestamps as `BIGINT`** milliseconds keeps the SQL identical on SQLite and MySQL.
- **Integrity in the database**, not only in Java: `CHECK` and foreign keys stop bad data even from other tools. The tests prove it (a bad line rolls back the whole order; a rating of 9 is refused).
- **Indexes** on `status`, `placed_at`, `order_line.item_id` serve the queue and report queries.
- **"Update, then insert if nothing changed"** is used instead of `INSERT ... ON CONFLICT` because it is plain portable SQL and shows what `executeUpdate`'s return value means.

## 5. REST API

Public: `GET /api/info`, `GET /api/menu`, `POST /api/quick-order`, `GET /api/promos`, `GET /api/promo`, `POST /api/orders`,
`GET|DELETE /api/orders/{token}`, `POST /api/orders/{token}/feedback`, `GET /api/orders/{token}/receipt`,
`GET /api/history`, `GET /api/board`, `GET /api/announcements`, `POST /api/staff/login`.

Staff (header `X-Staff-Token`; otherwise **401**): `GET /api/kitchen`, `POST /api/kitchen/auto`, `POST /api/kitchen/{token}/advance`,
`GET /api/analytics`, `GET /api/invoices`, `GET|POST /api/admin/menu`, `PUT|DELETE /api/admin/menu/{id}`, `GET /api/admin/export/{menu|orders}.csv`,
`POST /api/admin/import/menu`, `POST /api/admin/backup`, `GET /api/admin/backups`, `GET /api/admin/sql-report`,
`GET /api/admin/summary`, `GET /api/admin/log`.

Status codes: 400 bad input, 401 staff sign-in needed or wrong PIN, 404 unknown, 409 sold out or not allowed in this state, 429 too many wrong PINs, 500 server/database error.

## 6. Security measures

- All SQL with user data uses `PreparedStatement` placeholders (no SQL injection).
- Static file server refuses `../` paths. HTML output is escaped in the browser (`esc()`).
- Staff PIN compared in constant time, 5 wrong tries lock sign-in for 30 s, session tokens are random 192-bit values kept in `sessionStorage`.
- CSV export prefixes cells starting with `= + - @` so Excel cannot run them as formulas.
- Request bodies are size-limited; every numeric field has a range check.
