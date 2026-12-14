# Viva guide

## A. Ten-minute demo script

Start: `./run.sh --speed 6 --hold 10` (a cooking minute takes 6 seconds, new orders wait 10 s before cooking starts).
Open **http://localhost:8080** on the laptop and **http://localhost:8080/#board** on a second tab (the "TV").

| Min | Do | Say (and the syllabus topic) |
|---|---|---|
| 0:00 | Show the menu page, then the **Staff > Menu & data > Database** tab (sign in with PIN 1234) | "Data lives in SQLite through JDBC. These are the tables and row counts, and these are real SQL queries with JOIN and GROUP BY." *(JDBC architecture, SQL)* |
| 1:30 | Back on the menu: type in Quick order `2 chai, samosa x3, 1 veg thali` | "A `StreamTokenizer` splits the text into numbers and words, then matches dish names." *(File I/O, strings)* |
| 2:30 | Tick *Veg only*, sort by *Top rated*, point at *Trending* | "Filter and sort run on streams; trending is a stream with `groupingBy` and `limit`." *(Streams, lambdas)* |
| 3:30 | Pay with UPI (`riya@okbank`) and place the order | "One JDBC transaction saves the order and its lines. If a line fails the whole order rolls back." *(Transactions)* |
| 4:30 | Watch the TV tab and the ticker | "Cook threads were waiting in `wait()`; `notifyAll()` woke one. The Announcer thread consumes events from a bounded buffer." *(wait/notify, producer-consumer)* |
| 5:30 | Staff > **Kitchen** | "Each cook is a thread; this is its live `Thread.State`: TIMED_WAITING while cooking, WAITING when idle." *(Thread life-cycle)* |
| 6:30 | Mark ready, collect, then rate with stars on *My orders*; download the receipt | "Receipt is written with `FileWriter` and read back with `BufferedReader`." *(Character streams)* |
| 7:30 | **Menu & data**: Edit a dish price, add a new dish, then import CSV with a deliberately bad row | "CRUD with `PreparedStatement`; the importer keeps good rows and lists bad ones with line numbers." *(CRUD, CSV, validation)* |
| 9:00 | **Database > Back up now** | "Snapshot, then copied with `FileInputStream`/`FileOutputStream` using an 8 KB buffer." *(Byte streams)* |
| 9:30 | Terminal: `./run.sh console jdbc` | "Same thing step by step in plain JDBC, including the SQL-injection demo." |

If asked for a topic in isolation, run `./run.sh console <oop|strings|exceptions|collections|threads|jdbc|streams|generics|files|grabit>`.

## B. Likely questions and answers

### JDBC and SQL
**What is JDBC and how does a Java program reach the database?**
JDBC is the standard API in `java.sql`. Our code calls `DriverManager.getConnection(url)`; DriverManager finds the vendor driver (`org.sqlite.JDBC` in `lib/`), and the driver talks to the database. Only the URL and the driver jar change when you switch from SQLite to MySQL. (`JdbcDatabase.loadDriver`, `open`)

**Statement vs PreparedStatement?**
`Statement` sends complete SQL text; fine for fixed DDL (`createSchema`). `PreparedStatement` has `?` placeholders; the SQL is compiled once and values are sent separately, so input can never change the query structure, and it is faster when reused. All queries with user data use it.

**Show SQL injection.**
`./run.sh console jdbc` last section: the input `nobody' OR '1'='1` makes the concatenated query return every student; the prepared version returns nothing. (`findStudentsUnsafe` / `findStudentsSafe`, and a self-test.)

**What does `executeUpdate` return? `executeQuery`?**
`executeUpdate` returns the number of rows changed (0 for DDL). We use that to decide between UPDATE and INSERT. `executeQuery` returns a `ResultSet`, a cursor that starts *before* the first row; `next()` moves it.

**What is a transaction? Where do you use one?**
A group of statements that succeed or fail together (ACID). `JdbcSupport.inTransaction`: `setAutoCommit(false)`, run, `commit()`; on any exception `rollback()`. An order is one `customer_order` row plus several `order_line` rows; the test "a failing statement rolls the whole transaction back" proves none are left behind.

**Why `try-with-resources` for connections?**
A `Connection`, `Statement` and `ResultSet` hold native resources. try-with-resources closes them in reverse order even if an exception is thrown, so nothing leaks.

**Why can't you use `?` for a table name?**
Placeholders only stand for values, not identifiers. `countRows` therefore checks the name against a whitelist before putting it in the SQL.

**Why is price stored again in `order_line`?**
So changing or deleting a dish never alters old bills (a deliberate snapshot).

**Primary key, foreign key, `ON DELETE CASCADE`?**
PK identifies a row; FK makes `order_line.token` point to an existing order; cascade deletes child rows with their parent. SQLite checks FKs only when `foreign_keys` is on, which we set in `open()`.

**Why `BIGINT` for time?**
Same SQL on every database; Java converts with `Instant.ofEpochMilli`.

### Threads
**Thread vs process? Multiprogramming vs multithreading?**
A process has its own memory; threads inside it share memory. Multiprogramming = several programs in memory taking turns on the CPU; multithreading = several threads inside one program.

**Concurrency vs parallelism?**
Concurrency: tasks make progress in overlapping time (possible on one core by time slicing). Parallelism: tasks run at the same instant on different cores. `ThreadsDemo.sequentialVersusConcurrent` times it.

**`start()` vs `run()`?**
`start()` creates a new thread which then calls `run()`. Calling `run()` directly runs it on the *calling* thread, with no concurrency.

**Name the thread states and how a thread reaches each.**
NEW (created), RUNNABLE (started or ready/running), BLOCKED (waiting to enter a synchronized block), WAITING (`wait()`/`join()` without time), TIMED_WAITING (`sleep(ms)`, `wait(ms)`), TERMINATED. `ThreadsDemo.allStates` produces all of them; the Kitchen screen shows cooks switching between WAITING and TIMED_WAITING.

**What is a race condition? Show one.**
Two threads read-modify-write shared data and one update is lost. `ThreadsDemo.raceCondition`: 4 threads x 100000 increments give far fewer than 400000 with a plain `int`, exactly 400000 with `synchronized` or `AtomicInteger`. In the app: two students buying the last portion, solved by `MenuItem.reserve` being synchronized (test: 180 buyers, 150 portions, never oversold).

**`synchronized` method vs block? What is an intrinsic lock?**
Every object has one monitor. A synchronized method locks `this`; a block locks the object you name and can be smaller. Only one thread at a time may hold a given monitor.

**Why `while` and not `if` around `wait()`?**
After waking, the condition may be false again (another thread got there first, or a spurious wake-up). `while` re-checks. (`BoundedBuffer`, `OrderService.takeNext`)

**`notify()` vs `notifyAll()`? Why `notifyAll` in `BoundedBuffer`?**
`notify` wakes one arbitrary waiter, `notifyAll` wakes all. Producers and consumers wait on the *same* monitor for *different* conditions; `notify` could wake the wrong kind and the signal would be lost.

**What is `volatile`?**
It guarantees visibility (a write is seen by other threads) but not atomicity (`x++` is still unsafe). Used for `delivered` in `AnnouncementService`.

**Daemon thread?**
A background thread that does not keep the JVM alive. Cooks and the Announcer are daemons.

**How does shutdown work?**
`interrupt()` wakes a thread out of `sleep`/`wait` with `InterruptedException`; the thread restores state (a cook puts its order back in the queue) and exits; `join()` waits for it.

**How could this deadlock, and why doesn't it?**
Deadlock needs two locks taken in opposite orders. We always take the `OrderService` lock first, then item locks, never the reverse; listeners never block while holding the lock.

### Streams, lambdas, generics
**Lambda and functional interface?**
A lambda is a short anonymous implementation of an interface with exactly one abstract method (`@FunctionalInterface`). E.g. each promo rule is a `DoubleUnaryOperator`.

**Four kinds of method reference?**
static `Integer::parseInt`; unbound instance `String::toUpperCase`; bound instance `System.out::println`; constructor `ArrayList::new`. (`StreamsDemo`)

**Stream laziness?**
Intermediate operations (`filter`, `map`, `limit`) do nothing until a terminal operation (`toList`, `count`) runs, and `limit` stops early. `StreamsDemo.pipelines` shows it with `peek`.

**`map` vs `flatMap`?**
`map` is one-to-one; `flatMap` flattens "order -> its lines" into one stream of lines (`AnalyticsService`).

**Can a stream be reused?**
No: a second terminal operation throws `IllegalStateException`.

**What are generics for? What is type erasure?**
Compile-time type safety without casts. At run time `List<String>` and `List<Integer>` are both `List`, the type arguments are erased.

**`? extends T` vs `? super T`?**
PECS: *Producer Extends* (you only read from it), *Consumer Super* (you only write into it). `Lists.copyInto`.

**Why `T extends Comparable<? super T>` on `maxOf`?**
So that `compareTo` exists, and so a subclass can use its parent's ordering.

### Collections
**ArrayList vs LinkedList? HashSet vs LinkedHashSet vs TreeSet?**
ArrayList: fast index access. LinkedList: cheap add/remove at both ends. HashSet: fastest membership, no order. LinkedHashSet: insertion order. TreeSet: sorted, O(log n), needs `Comparable`/`Comparator`. Where used: see `SYLLABUS_MAP.md`, Unit IV.

**Why a PriorityQueue for waiting orders?**
`poll()` always returns the smallest element by `Order.compareTo` (oldest first) in O(log n), and a cancelled order is removed with `remove(Object)`.

**Comparable vs Comparator?**
Comparable is the one natural order inside the class; a Comparator is an external, swappable order (`Comparator.comparing(...).thenComparing(...)`).

**What is `ConcurrentModificationException`?**
Raised when a list is changed during a for-each. Use `Iterator.remove()`. (`CollectionsDemo.iterators`)

### Exceptions and files
**Checked vs unchecked? Why is `DatabaseException` unchecked?**
Checked must be declared/handled (`IOException`, our `GrabItException`). Unchecked (`RuntimeException`) need not be. Storage failures cannot be fixed by the caller, so wrapping them unchecked keeps every service method free of `throws SQLException` (exception translation, original kept as the *cause*).

**What does `finally` do when there is a `return` in `try`?**
It still runs before the method returns. (`ExceptionsDemo.finallyOrder`)

**Byte stream vs character stream?**
Bytes (`FileInputStream/OutputStream`) for any data (a database file); characters (`FileReader/Writer`) decode/encode text using a charset. We name UTF-8 explicitly so it works the same on every OS.

**What does `read(byte[])` return?**
The number of bytes filled, or -1 at end of file; that is why the copy loop writes `n` bytes, not the whole buffer.

**What is `StreamTokenizer`?**
A tokenizer over a character stream: numbers arrive in `nval`, words in `sval`, other characters as themselves. `QuickOrderParser`.

**How do you protect CSV import?**
Every row is validated (same rules as the admin form), a bad row is reported with its line number and skipped, duplicate ids in one file are rejected via `HashSet.add`, and exported cells starting with `=` are escaped.

### OOP and design
**Abstract class vs interface?**
Abstract class: shared state and partial implementation, single inheritance (`MenuItem`). Interface: a capability a class promises, many allowed (`Preparable`, `Comparable`).

**Where is polymorphism in the project?**
`List<MenuItem>` holding four subclasses; each `getPrepMinutes()` / `describe()` call runs the subclass version. Also `Database db` pointing at `JdbcDatabase` or `FileDatabase`.

**Why is `MenuItemFactory` needed?**
A database row only holds the category and a number; the factory rebuilds the right subclass.

**What is `static` here?**
`MenuItem.itemsCreated` (one shared counter) and `TokenGenerator` (one shared token sequence).

**Tell me one thing you refactored.**
Every DAO used to need the same open/try/catch/close code. It moved into `JdbcSupport.inConnection` / `inTransaction`, and row mapping into lambdas (`RowMapper`), so a DAO method is 3-6 lines.

## C. Know your numbers
- 64 source files, about 7,000 lines of Java; 45 self-tests (`docs/TEST_REPORT.txt`), including 180 concurrent buyers and real HTTP calls.
- 6 tables, 4 DAOs, 2 `Database` implementations, 3 long-running thread kinds (HTTP pool, cooks, announcer).
