# Syllabus map: where each topic lives in GrabIt

Paths are relative to `src/com/grabit/`. **Demo** is the console program that shows the topic on its own:
`./run.sh console <name>` (or `run.bat console <name>`). "In the app" means the topic does real work in the canteen
system, not just in a demo.

## Unit I: Object-oriented programming (sessions 1-5)

| Topic | In the app | Demo |
|---|---|---|
| Classes, objects, constructors | `model/Order`, `model/OrderLine`, `model/Feedback` (a `record`) | `oop` |
| `this`, `static` | `model/MenuItem`: static `itemsCreated` counter (an `AtomicInteger`); constructor chaining in `demo/OopDemo.Cook` | `oop` |
| Inheritance | `MenuItem` is the parent of `MainCourse`, `Snack`, `Beverage`, `Dessert` | `oop` |
| Polymorphism | `describe()`, `getPrepMinutes()`, `getTag()`, `getVariant()` differ per subclass; one `List<MenuItem>` holds all four kinds | `oop` |
| Abstraction, interfaces | `MenuItem` is abstract; interfaces `Preparable`, `Reportable`, `Comparable`, `Database`, `Dao<T,ID>`, `OrderListener` | `oop` |
| Short object-modelling exercise | `demo/OopDemo`: canteen staff payroll (abstract `Staff`, `Cook`, `Cashier`, interface `Payable`) | `oop` |

## Unit II: Arrays, strings, wrappers (sessions 6-9)

| Topic | In the app | Demo |
|---|---|---|
| Multi-dimensional arrays | `service/AnalyticsService`: `int[][] heat` (section x hour); the Sales heat map | `strings` |
| String immutability, pool, comparison, search, manipulation | `util/Validator.requireName` (trim, regex, title case); `io/QuickOrderParser` | `strings` |
| Formatting | `io/ReceiptWriter` (`String.format` fixed-width columns) | `strings` |
| `StringBuilder` / `StringBuffer` | `ReceiptWriter.render`, `CsvService.formatRow` (StringBuilder); StringBuffer contrasted in the demo | `strings` |
| Wrapper classes | `Validator.requireInt` / `requireMoney` (Integer, Double, boxing, `valueOf`, `NumberFormatException`) | `strings` |

## Unit III: Exceptions (sessions 10-12) and integrated practice (13-15)

| Topic | In the app | Demo |
|---|---|---|
| Checked vs unchecked | checked: `exception/GrabItException` family; unchecked: `ValidationException`, `DatabaseException` | `exceptions` |
| try / catch / finally, multi-catch | `web/WebServer.handleApi` (multi-catch, one handler per status code); `db/JdbcSupport.inTransaction` (multi-catch, `finally`) | `exceptions` |
| Propagation, `throw` / `throws` | exceptions travel from `JdbcDatabase` up through `OrderService` to `WebServer` | `exceptions` |
| Custom exceptions | `OutOfStockException`, `InvalidOrderException`, `PaymentException`, `DatabaseException`, ... | `exceptions` |
| try-with-resources, exception translation | every JDBC method and every file method; `SQLException` becomes `DatabaseException` | `exceptions`, `jdbc` |
| Input validation | `Validator`, `MenuItemFactory.fromInput`, CSV import (bad rows reported with line numbers) | `exceptions` |
| Test case structure, debugging | `test/SelfTests`: arrange / act / assert; `docs/TEST_REPORT.txt` | |

## Unit IV: Collections (sessions 16-25)

| Topic | In the app | Demo |
|---|---|---|
| `ArrayList` | menu lists returned by `MenuService.menuFor`, order lines | `collections` |
| `LinkedList` | `AnnouncementService.recent` (constant-time `addFirst` / `removeLast`) | `collections` |
| `HashSet` | `CsvService.readMenu`: `seenIds.add(id)` detects an id repeated in one file | `collections` |
| `LinkedHashSet` | `AnalyticsService.trendingIds`: unique **and** ranked | `collections` |
| `TreeSet` | `AnalyticsService`: students served, sorted and unique | `collections` |
| `HashMap` / `LinkedHashMap` / `TreeMap` | `JdbcDatabase` (id lookups); `MenuService.items` (keeps menu order); `AnalyticsService` 7-day trend (sorted dates) | `collections` |
| `Queue` / `Deque` / `PriorityQueue` | `OrderService.waiting` is a `PriorityQueue<Order>` (oldest first); `EventLog.tail` and `BoundedBuffer` use `Deque` | `collections` |
| `Iterator` / `ListIterator` | `OrderService.queueInfo` (position in line via `ListIterator`) | `collections` |
| `Comparable` | `Order` (first come, first served), `MenuItem` (by name) | `collections` |
| `Comparator` | `MenuService.menuFor` (section, then name), `Lists.topN`, analytics sorting | `collections` |
| `Collections` utilities, record management | `demo/CollectionsDemo.records()`: sort, max, min, frequency, reverse, swap, shuffle, binarySearch, unmodifiableList | `collections` |

## Unit V: Multithreading (sessions 26-33)

| Topic | In the app | Demo |
|---|---|---|
| Program / process / thread, sequential vs concurrent, concurrency vs parallelism | explained and timed in the demo | `threads` |
| `Thread`, `Runnable`, `start()` vs `run()` | `service/KitchenService`: each cook is a `Thread` running a `Runnable` | `threads` |
| `sleep()`, `join()`, `interrupt()` | cooks "cook" with `sleep`; `KitchenService.stop()` interrupts then joins; `AnnouncementService.stop()` | `threads` |
| Life-cycle states | the **Kitchen** screen shows each cook's live state; `ThreadsDemo.allStates` reaches all six | `threads` |
| Daemon threads, priorities | cooks and the Announcer are daemon threads | `threads` |
| Race condition, critical section | `ThreadsDemo.raceCondition` (lost updates vs `synchronized` vs `AtomicInteger`) | `threads` |
| `synchronized` methods/blocks, intrinsic locks | `OrderService` (all state changes), `MenuItem.reserve`; test: 180 simultaneous buyers cannot oversell | `threads` |
| Atomicity, visibility | `TokenGenerator` and `MenuItem` use `AtomicInteger`; `volatile int delivered` in `AnnouncementService`; `ThreadsDemo.visibility` | `threads` |
| `wait()`, `notify()`, `notifyAll()`, guarded blocks | `OrderService.takeNext` (cooks `wait()` while there is no order; `place` calls `notifyAll()`); `util/BoundedBuffer<T>` | `threads` |
| Producer-consumer | cooks and web threads **produce** announcements into a `BoundedBuffer`; the Announcer thread **consumes** them into the ticker and `logs/grabit.log` | `threads` |

## Unit VI: JDBC (sessions 34-42)

| Topic | In the app | Demo |
|---|---|---|
| Relational / SQL concepts | `schema.sql` / `db/Schema`: 6 tables, primary keys, foreign keys with `ON DELETE CASCADE`, `CHECK` constraints, indexes; JOIN / GROUP BY / HAVING in `JdbcDatabase.sqlReport` | `jdbc` |
| JDBC architecture, drivers, URL, `DriverManager`, `Connection` | `JdbcDatabase`: `loadDriver` (`Class.forName`), `open()` (`DriverManager.getConnection`), URL `jdbc:sqlite:...` or `jdbc:mysql:...` | `jdbc` |
| `Statement`, `executeUpdate` (DDL) | `JdbcDatabase.createSchema`, `countRows`, `backupTo` (fixed SQL, no user input) | `jdbc` |
| `PreparedStatement`, `executeQuery`, `executeUpdate`, parameter binding | every DAO method, through `db/Jdbc.query` / `Jdbc.update` | `jdbc` |
| Secure SQL | `findStudentsUnsafe` vs `findStudentsSafe`; test "PreparedStatement stops SQL injection"; table names whitelisted in `countRows` | `jdbc` |
| Resource management | try-with-resources on `Connection`, `Statement`, `ResultSet` everywhere | `jdbc` |
| CRUD | menu: `MenuDao` (admin screen); orders: `OrderDao`; feedback: `FeedbackDao`; stock: `StockDao` | `jdbc` |
| `ResultSet` cursor, typed getters, object mapping | `rs.next()`, `getString/getInt/getDouble/getLong`; rows become `MenuItem` (right subclass, via `MenuItemFactory`), `Order`, `Feedback` | `jdbc` |
| Transactions, batch | `JdbcSupport.inTransaction` (`setAutoCommit(false)`, `commit`, `rollback`); `addBatch` / `executeBatch` for order lines | `jdbc` |
| `ResultSetMetaData` | `JdbcDatabase.report` prints any query without knowing its columns | |

## Unit VII: Lambdas, streams, generics (sessions 43-48)

| Topic | In the app | Demo |
|---|---|---|
| Lambda syntax, functional interfaces | `Promotions` (`DoubleUnaryOperator` per promo code); `OrderListener` and `Jdbc.Binder` / `RowMapper` / `SqlAction` (own `@FunctionalInterface`s) | `streams` |
| Method references (all four kinds) | `MenuItem::getName`, `MenuItemFactory::fromInput`, `announcements::onOrderEvent`, `TreeSet::new` | `streams` |
| `Predicate`, `and()` | `MenuService.menuFor` combines three predicates | `streams` |
| Stream sources and pipelines, laziness | `AnalyticsService.today`, `OrderService.history`, `OrderService.publicBoard` | `streams` |
| `filter`, `map`, `sorted`, `distinct`, `limit`, `skip` | `Page.of` (`skip` + `limit`), `OrderService.history` (`filter` + `sorted`), `AnalyticsService` (`distinct`, `limit`) | `streams` |
| Collectors | `groupingBy`, `summingInt`, `counting`, `toCollection`, `summarizingInt` in `AnalyticsService` / `FeedbackService.byDish` | `streams` |
| Generic classes | `Page<T>`, `BoundedBuffer<T>`, `Dao<T,ID>`, `JdbcDao<T,ID>`, `CsvService.ImportResult<T>` | `generics` |
| Generic methods, bounded types | `Lists.topN`, `Lists.maxOf` (`T extends Comparable<? super T>`), `Lists.sumBy`, `Jdbc.query` (`<R>`) | `generics` |
| Wildcards (PECS), diamond, type safety | `Lists.copyInto(List<? super T>, List<? extends T>)`; `new ArrayList<>()` everywhere | `generics` |

## Unit VIII: File handling (sessions 49-54)

| Topic | In the app | Demo |
|---|---|---|
| Byte streams: `FileInputStream`, `FileOutputStream` | `io/BackupService` (database backup, 8 KB buffer copy); `WebServer.sendFile` streams a download | `files` |
| Character streams: `FileReader`, `FileWriter` | `io/ReceiptWriter`, `io/EventLog` (append mode), `io/CsvService` | `files` |
| `StreamTokenizer` | `io/QuickOrderParser`: "2 chai, samosa x3" becomes cart lines | `files` |
| Text / CSV read-write with validation | `CsvService.read` (per-row validation, error list with line numbers), admin **Import / export** screen | `files` |
| Collection import / export | `CsvService.readMenu` returns `List<MenuItem>`; `MenuService.importItems` upserts them | `files` |
| Exception-safe resource handling | try-with-resources and `finally` in all `io` classes | `files` |

## Unit IX: Guided project (sessions 55-60)

| Activity | Evidence |
|---|---|
| Problem definition, use cases, class/package structure | `README.md`, `docs/ARCHITECTURE.md` |
| Data model, collection/persistence choice | `schema.sql`, `docs/ARCHITECTURE.md` (database design), `db/Database` with two implementations |
| Core modules, integration, JDBC persistence, stream-based reporting, concurrency | the whole `src/` tree |
| Testing, input validation, exception handling, refactoring | `test/SelfTests` (45 tests), `docs/TEST_REPORT.txt`; JDBC helpers (`Jdbc`, `JdbcSupport`) remove repeated try/catch code |
| Documentation and viva preparation | `docs/ARCHITECTURE.md`, `docs/VIVA_GUIDE.md` |
