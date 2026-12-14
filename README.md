# GrabIt: college canteen pre-order system

Students pick food on their phone, pay, get a token, and collect it when the counter display says *ready*.
Canteen staff run the kitchen, edit the menu and see sales from the same app.

Pure Java (no frameworks) with a plain HTML/CSS/JavaScript front end.
**Storage is a real SQL database through JDBC** (embedded SQLite, nothing to install; MySQL also works).

![stack](https://img.shields.io/badge/Java-17%2B-orange) ![tests](https://img.shields.io/badge/self--tests-45%20passing-brightgreen)

## Run it

You need a **JDK 17 or newer** (`javac -version` must work).

| | Linux / macOS | Windows |
|---|---|---|
| Start the app | `./run.sh` | `run.bat` |
| Run the tests | `./run.sh test` | `run.bat test` |
| Console programs | `./run.sh console` or `./run.sh console jdbc` | `run.bat console jdbc` |

Then open **http://localhost:8080**. The first start creates `data/grabit.db` and fills it with the standard menu and a week of sample orders.

Useful options (put them after `./run.sh`):

```
--college "ABC Institute of Technology"   name shown in the header, receipts and counter display
--pin 4321                                staff PIN (default 1234)
--port 9000                               web port
--speed 60                                real seconds per cooking minute (default 4 = fast demo, 60 = real time)
--cooks 3                                 number of cook threads
--storage file                            use plain text files instead of the SQL database
--db jdbc:mysql://localhost:3306/grabit --db-user root --db-pass secret     use MySQL (see below)
--migrate-legacy data_old                 copy orders from the old text-file version into the SQL database
```

Delete the `data/` folder to start again from a clean canteen.

## What you can do

**Students**
- Browse the menu by day, search, filter *veg only*, sort by rating / speed / price; *Trending* badge and star ratings on dishes
- **Quick order**: type `2 masala chai, samosa x3 and 1 veg thali` and the cart fills itself
- Pay with UPI, card, wallet or at the counter; promo codes (`GRAB10`, `CAMPUS20`, `FIRSTBITE`)
- Get a token, watch the live progress, cancel during the short hold window, download a text receipt
- Rate a collected order with stars; browse past orders (paged)
- Live announcement ticker; **Live board** (`#board`) is the big counter-display screen for a TV

**Staff** (lock icon, PIN): *Bills* (print an invoice for each order, see below), *Kitchen* (live cook threads, advance orders), *Sales* (dashboard with ratings and regulars),
*Menu & data* (add / edit / delete dishes, CSV import and export, SQL reports, database backup, event log)

## Printing bills at the counter

1. On the counter computer (the one with the printer) open the app, press **Staff** and enter the PIN. It opens on **Bills**.
2. A **New order** pop-up appears on every staff screen. Press **Print bill** and give the bill to the customer. Each order also has a print button on *Bills* and *Kitchen*.
3. Optional: switch on **Print new orders automatically** and keep that tab open. It prints orders placed from then on.

The browser shows its print dialog each time. To print silently on the default printer, start Chrome with `--kiosk-printing` (close all Chrome windows first).
The bill is laid out for an 80 mm thermal roll and also prints on A4. It is not a GST tax invoice (no GSTIN or tax breakup).
Which bills were printed is remembered by that browser only, so switch auto-print on at one computer.

## Project layout

```
src/com/grabit/
  Main.java, ConsoleDemo.java      start-up and the per-topic console programs
  model/        MenuItem (abstract) + MainCourse/Snack/Beverage/Dessert, Order, OrderLine, Feedback, MenuItemFactory
  service/      MenuService, OrderService, KitchenService (cook threads), AnnouncementService, FeedbackService,
                AnalyticsService (streams), PaymentService, Promotions, StaffAuth, SeedData
  db/           Database (interface), JdbcDatabase + Dao / JdbcDao / Jdbc (JDBC), FileDatabase (text files), Schema
  io/           CsvService, ReceiptWriter, BackupService (byte streams), EventLog, QuickOrderParser (StreamTokenizer)
  util/         Page<T>, Lists, BoundedBuffer<T> (wait/notify), Validator, Json, TokenGenerator
  exception/    GrabItException (checked) and unchecked ones, DatabaseException
  web/          WebServer (REST API + static files), AppContext
  demo/         one console program per syllabus unit
test/           SelfTests (45 tests, includes real HTTP calls)
web/            index.html, app.js (students), staff.js (staff, admin, board), bills.js (invoices), style.css, fonts/
lib/            sqlite-jdbc.jar (the JDBC driver)
schema.sql      the database design as SQL
docs/           SYLLABUS_MAP.md, ARCHITECTURE.md, VIVA_GUIDE.md, TEST_REPORT.txt
```

## Documentation for the evaluation

| File | What it answers |
|---|---|
| [docs/SYLLABUS_MAP.md](docs/SYLLABUS_MAP.md) | For every syllabus session: where it is in the code and how to demonstrate it |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Layers, data flow, threads, database design (ER diagram), API list |
| [docs/VIVA_GUIDE.md](docs/VIVA_GUIDE.md) | A 10-minute demo script and likely viva questions with answers |
| [docs/TEST_REPORT.txt](docs/TEST_REPORT.txt) | Output of `./run.sh test` |

## Using MySQL instead of SQLite

1. Create an empty database: `CREATE DATABASE grabit;`
2. Download MySQL Connector/J (`mysql-connector-j-x.y.z.jar`) and put it in `lib/`
3. `./run.sh --db "jdbc:mysql://localhost:3306/grabit" --db-user root --db-pass yourpassword`

The tables are created automatically. The SQL is standard and avoids vendor-specific syntax, but **MySQL was not available while this was built, so only SQLite has been run and tested.** Backup (`BACKUP TO`) is SQLite-only.

## Known limits (honest list)

- Tokens like `GB-101` are sequential, so a curious student could look at another student's order. A real deployment would tie orders to a student login.
- One shared staff PIN, plain HTTP. Fine for a lab or campus network, not for the open internet.
- Dish photos come from Unsplash and need internet; without it the emoji artwork is shown.
- Payments are simulated (no real gateway).
