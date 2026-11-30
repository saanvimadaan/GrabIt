# GrabIt - Campus Canteen Pre-Order and Queue Management

Students browse the daily menu, add dishes to a cart, apply a promo code, pay (UPI, card, wallet or at the
counter), get a pickup token, watch their place in the queue, and collect when the counter display shows the token as ready. The kitchen has its
own screen, and a sales dashboard shows the day's numbers.

Pure Java 17+ (tested on 21) on the back end, plain HTML/CSS/JavaScript on the front end, a file-based
database. **No Maven, no libraries, nothing to install except the JDK.**

## Run it

```
./run.sh            (Windows: run.bat)
```

Open http://localhost:8080. Useful options: `--port 9000`, `--speed 60` (kitchen in real time; the
default 4 means one kitchen minute takes 4 seconds so a demo finishes quickly), `--cooks 3`,
`--hold 20` (seconds a new order waits before a cook starts it, so a student can still cancel).

| Command | What it does |
|---|---|
| `./run.sh test` | 15 self-tests, including 180 threads fighting over 150 portions |
| `./run.sh console` | Short console programs for strings, wrappers, 2-D arrays, collections, exceptions, threads |

The first start fills the database with a week of sample orders so the Sales page has data.
Delete the `data/` folder to start with an empty canteen.

## What to demo (3 minutes)

1. **Menu**: switch days (Mon-Sun menus differ), search "chai", filter by section.
2. Add dishes, open the **Cart**, apply a promo code (`GRAB10`, `CAMPUS20`, `FIRSTBITE`), press **Proceed to payment**,
   pick UPI / card / wallet / pay at counter, pay: a token such as `GB-104` appears with a receipt, your queue
   position and ETA. Try card `4000 0000 0000 0002` or a UPI id ending `@fail` to see a declined payment,
   and `4242 4242 4242 4242` (any future expiry, any CVV) for a successful card payment.
3. **Track order**: the progress steps move as the cooks work; press **Cancel** while it is still in line.
4. **Kitchen**: each ticket shows `Paid` or `Collect ₹X` so the counter knows what to take. Two cook threads show live states (`TIMED_WAITING` = busy, `WAITING` = idle). Switch off
   auto-cook and move orders by hand (Start cooking, Mark ready, Hand over).
5. **Sales**: revenue, best sellers, 7-day trend, section share, hour-by-section heat map.

## Where each syllabus topic lives

| Topic | Where in the code |
|---|---|
| Classes, objects, methods, constructors, `this`, `static` | `model/*`; `MenuItem.itemsCreated` (static), `TokenGenerator` (static utility), `this(...)` chaining in `MainCourse`, `Order` |
| Inheritance, polymorphism | `MenuItem` -> `MainCourse`, `Snack`, `Beverage`, `Dessert`; each overrides `getPrepMinutes()`, `getTag()`, `describe()` |
| Abstraction, interfaces | `abstract MenuItem.getCategory()`; interfaces `Preparable`, `Reportable`, `Database`, `Comparable` |
| Multi-dimensional arrays | `AnalyticsService` heat map `int[][] heat` (section x hour); `ConsoleDemo.arrays()` |
| String pool, immutability, formatting, StringBuilder | `ConsoleDemo.strings()`, `Json` (StringBuilder), `Validator.titleCase`, `String.format` tokens |
| Wrapper classes | `Validator.requireQty` (Integer, parseInt, boxing), `ConsoleDemo.wrappers()` |
| Checked / unchecked exceptions, custom, throw/throws, multi-catch, finally | `exception/*` (`GrabItException` checked, `ValidationException` unchecked); `OrderService.place` (rollback and rethrow), `WebServer.handleApi` (multi-catch) |
| Debugging, input validation, test cases | `Validator`, `test/.../SelfTests.java` (Arrange / Act / Assert) |
| ArrayList, LinkedList, HashSet, LinkedHashSet, TreeSet | `ConsoleDemo.collections()`; menu list in `MenuService` |
| HashMap, LinkedHashMap, TreeMap, Queue/Deque/PriorityQueue, Iterator/ListIterator | `OrderService` (`LinkedHashMap` orders, `PriorityQueue` waiting line, `ListIterator` for queue position), `AnalyticsService` (`HashMap`, `TreeMap`) |
| Comparable / Comparator, sorting | `Order.compareTo` (first come first served), `MenuItem.compareTo`, comparator chains in `MenuService`, best-seller sort in `AnalyticsService` |
| Lambdas, records, functional interfaces | `Promotions` (each promo rule is a `DoubleUnaryOperator` lambda, `Promo` is a record) |
| Threads, Runnable, start/sleep/join/interrupt | `KitchenService.Cook` (Runnable), `stop()` uses interrupt + join |
| Thread life-cycle, daemon threads, priorities | Cook threads are daemon; states shown live on the Kitchen page; `ConsoleDemo.threads()` |
| Race conditions, synchronized, intrinsic locks, atomicity, visibility | `OrderService` (synchronized methods, `wait/notifyAll`), `MenuItem.reserve`, `AtomicInteger` in `TokenGenerator`, `volatile` in `Order`; the 180-buyer test |

## Architecture

```
browser (web/)  --HTTP/JSON-->  WebServer  -->  OrderService  <-- KitchenService (cook threads)
                                     |               |
                                MenuService     Database (interface)
                                AnalyticsService     |
                                                FileDatabase  -> data/orders.db, data/menu_stock.db
```

REST API (all JSON): `GET /api/menu?day=&q=&category=`, `GET /api/promos`, `GET /api/promo?code=&subtotal=`,
`POST /api/orders` (body: `name`, `items`, optional `promo`, `payment: {method, upiId | cardNumber, cardName, expiry, cvv | wallet}`), `GET|DELETE /api/orders/{token}`,
`GET /api/kitchen`, `POST /api/kitchen/auto`, `POST /api/kitchen/{token}/advance`, `GET /api/analytics`.

## Database

`FileDatabase` keeps orders (with their payment receipt and promo) and the day's remaining stock in text files (written atomically). It sits
behind the `Database` interface, and `schema.sql` contains the equivalent tables (MySQL / PostgreSQL /
SQLite) if you want to write a JDBC version. That needs the vendor's driver jar, which is why it is not
bundled.

## Notes and limits

- Kitchen and Sales pages are open to everyone because this is a demo; a real deployment would add staff login.
- **Payments are a demo.** `PaymentService` validates UPI ids, card numbers (Luhn check), expiry and CVV, then
  approves; no money moves. Card numbers and CVVs are never stored or logged, only the method and a receipt
  reference (`PAY-XXXXXXXX`). A real shop would replace `PaymentService.charge` with a gateway such as Razorpay.
- Placing an order is all-or-nothing: a bad promo code or a refused payment gives the reserved portions back.
- Orders saved by the older version (no payment fields) still load and count as "pay at the counter".
- The page loads two Google Fonts when online and falls back to system fonts offline.
- Queue ETA = (work in front of you + what the cooks are still doing) / number of cooks + your own cooking time.
