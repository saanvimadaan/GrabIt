package com.grabit;

import com.grabit.db.Database;
import com.grabit.db.FileDatabase;
import com.grabit.db.JdbcDatabase;
import com.grabit.db.Schema;
import com.grabit.exception.DatabaseException;
import com.grabit.exception.GrabItException;
import com.grabit.exception.InvalidOrderException;
import com.grabit.exception.OutOfStockException;
import com.grabit.exception.PaymentException;
import com.grabit.exception.ValidationException;
import com.grabit.io.BackupService;
import com.grabit.io.CsvService;
import com.grabit.io.EventLog;
import com.grabit.io.QuickOrderParser;
import com.grabit.io.ReceiptWriter;
import com.grabit.model.Beverage;
import com.grabit.model.Dessert;
import com.grabit.model.Feedback;
import com.grabit.model.MainCourse;
import com.grabit.model.MenuItem;
import com.grabit.model.Order;
import com.grabit.model.OrderLine;
import com.grabit.model.OrderStatus;
import com.grabit.model.Snack;
import com.grabit.service.AnalyticsService;
import com.grabit.service.AnnouncementService;
import com.grabit.service.FeedbackService;
import com.grabit.service.KitchenService;
import com.grabit.service.MenuService;
import com.grabit.service.OrderListener;
import com.grabit.service.SeedData;
import com.grabit.service.StaffAuth;
import com.grabit.service.OrderService;
import com.grabit.service.OrderService.LineRequest;
import com.grabit.util.BoundedBuffer;
import com.grabit.util.Json;
import com.grabit.util.Lists;
import com.grabit.util.Page;
import com.grabit.util.TokenGenerator;
import com.grabit.util.Validator;
import com.grabit.web.AppContext;
import com.grabit.web.WebServer;

import java.io.StringReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.IntSummaryStatistics;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Tiny test runner (no JUnit needed). Each test follows the Arrange / Act / Assert structure.
 * Run with:  ./run.sh test
 */
public class SelfTests {

    private static int passed = 0;
    private static int failed = 0;

    @FunctionalInterface
    interface TestBody {
        void run() throws Exception;
    }

    public static void main(String[] args) throws Exception {
        test("polymorphism: each subclass has its own prep time and description", () -> {
            MenuItem meal = new MainCourse("T1", "Test Meal", 50, 5, "x", "d", EnumSet.allOf(DayOfWeek.class), false);
            MenuItem snack = new Snack("T2", "Test Snack", 20, 5, "x", "d", EnumSet.allOf(DayOfWeek.class), 3);
            MenuItem drink = new Beverage("T3", "Test Tea", 10, 5, "x", "d", EnumSet.allOf(DayOfWeek.class), true);
            assertEquals(10, meal.getPrepMinutes());
            assertEquals(5, snack.getPrepMinutes());
            assertEquals(2, drink.getPrepMinutes());
            assertTrue(meal.describe().contains("non-veg"), "meal description");
            assertTrue(drink.describe().contains("hot"), "drink description");
        });

        test("stock: reserve fails when not enough portions", () -> {
            MenuItem item = new Snack("T4", "Few", 20, 3, "x", "d", EnumSet.allOf(DayOfWeek.class), 0);
            assertTrue(item.reserve(2), "first reserve");
            assertTrue(!item.reserve(2), "second reserve must fail");
            assertEquals(1, item.getStock());
        });

        test("menu search is case-insensitive and filters by category", () -> {
            MenuService menu = new MenuService(new FileDatabase(tempDir()));
            List<MenuItem> found = menu.menuFor(DayOfWeek.MONDAY, "CHAI", null);
            assertEquals(1, found.size());
            assertEquals("B01", found.get(0).getId());
            for (MenuItem i : menu.menuFor(DayOfWeek.MONDAY, null, "Desserts")) {
                assertEquals("Desserts", i.getCategory());
            }
        });

        test("validation: names are cleaned, bad names and quantities are rejected", () -> {
            assertEquals("Riya Sharma", Validator.requireName("  riya   SHARMA "));
            assertThrows(ValidationException.class, () -> Validator.requireName("R2D2"));
            assertThrows(ValidationException.class, () -> Validator.requireName(null));
            assertEquals(3, Validator.requireQty("3"));
            assertThrows(ValidationException.class, () -> Validator.requireQty("abc"));
            assertThrows(ValidationException.class, () -> Validator.requireQty(0.0));
            assertEquals("GB-101", Validator.requireToken(" gb-101 "));
        });

        test("json: values survive a write/read round trip", () -> {
            Map<String, Object> m = Map.of("name", "Chai \"special\"", "qty", 2, "tags", List.of("hot", "sweet"));
            Object back = Json.parse(Json.stringify(m));
            assertTrue(back instanceof Map<?, ?>, "map");
            Map<?, ?> bm = (Map<?, ?>) back;
            assertEquals("Chai \"special\"", bm.get("name"));
            assertEquals(2.0, bm.get("qty"));
            assertEquals(2, ((List<?>) bm.get("tags")).size());
        });

        test("order flow: place, queue position, cancel restores stock", () -> {
            Fixture f = new Fixture();
            int before = f.menu.find("B01").orElseThrow().getStock();
            Order a = f.orders.place("Aarav", List.of(new LineRequest("B01", 2)));
            Order b = f.orders.place("Diya", List.of(new LineRequest("S01", 1)));
            Order c = f.orders.place("Kabir", List.of(new LineRequest("D01", 1)));
            assertEquals(before - 2, f.menu.find("B01").orElseThrow().getStock());
            assertEquals(1, f.orders.queueInfo(a.getToken()).get("position"));
            assertEquals(2, f.orders.queueInfo(b.getToken()).get("position"));
            assertEquals(3, f.orders.queueInfo(c.getToken()).get("position"));

            f.orders.cancel(a.getToken());
            assertEquals(before, f.menu.find("B01").orElseThrow().getStock());
            assertEquals(1, f.orders.queueInfo(b.getToken()).get("position"));
            assertEquals(OrderStatus.CANCELLED, f.orders.get(a.getToken()).getStatus());
        });

        test("order rules: empty tray, unknown item, out of stock, cancel after start", () -> {
            Fixture f = new Fixture();
            assertThrows(InvalidOrderException.class, () -> f.orders.place("Aarav", List.of()));
            assertThrows(InvalidOrderException.class, () -> f.orders.place("Aarav", List.of(new LineRequest("ZZ9", 1))));

            MenuItem chai = f.menu.find("B01").orElseThrow();
            chai.setStock(1);
            assertThrows(OutOfStockException.class, () -> f.orders.place("Aarav", List.of(new LineRequest("B01", 2))));
            assertEquals(1, chai.getStock());     // failed order must not keep any reservation

            Order o = f.orders.place("Aarav", List.of(new LineRequest("B01", 1)));
            f.orders.advance(o.getToken());       // kitchen starts it
            assertThrows(InvalidOrderException.class, () -> f.orders.cancel(o.getToken()));
        });

        test("all-or-nothing: a failing line rolls back the lines before it", () -> {
            Fixture f = new Fixture();
            int chaiBefore = f.menu.find("B01").orElseThrow().getStock();
            f.menu.find("S01").orElseThrow().setStock(0);
            assertThrows(OutOfStockException.class, () -> f.orders.place("Aarav",
                    List.of(new LineRequest("B01", 2), new LineRequest("S01", 1))));
            assertEquals(chaiBefore, f.menu.find("B01").orElseThrow().getStock());
        });

        test("cancel window: a cook does not take an order before the hold has passed", () -> {
            FileDatabase db = new FileDatabase(tempDir());
            OrderService svc = new OrderService(new MenuService(db), db, 1, 1, 400);
            svc.place("Aarav", List.of(new LineRequest("B01", 1)));
            long start = System.currentTimeMillis();
            Order taken = svc.takeNext();
            long waited = System.currentTimeMillis() - start;
            assertTrue(waited >= 300, "cook should have waited, waited only " + waited + " ms");
            assertEquals(OrderStatus.PREPARING, taken.getStatus());
        });

        test("concurrency: 180 simultaneous buyers can never oversell 150 portions", () -> {
            Fixture f = new Fixture();
            MenuItem chai = f.menu.find("B01").orElseThrow();
            int stock = chai.getStock();
            int buyers = stock + 30;
            ExecutorService pool = Executors.newFixedThreadPool(16);
            List<Callable<Boolean>> jobs = new ArrayList<>();
            for (int i = 0; i < buyers; i++) {
                jobs.add(() -> {
                    try {
                        f.orders.place("Buyer", List.of(new LineRequest("B01", 1)));
                        return true;
                    } catch (OutOfStockException e) {
                        return false;
                    }
                });
            }
            int ok = 0;
            for (Future<Boolean> r : pool.invokeAll(jobs)) {
                if (r.get()) ok++;
            }
            pool.shutdown();
            assertEquals(stock, ok);
            assertEquals(0, chai.getStock());
            assertEquals(stock, f.orders.allOrders().size());
        });

        test("tokens: unique and correctly formatted under many threads", () -> {
            ExecutorService pool = Executors.newFixedThreadPool(8);
            List<Callable<String>> jobs = new ArrayList<>();
            for (int i = 0; i < 400; i++) {
                jobs.add(TokenGenerator::next);
            }
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (Future<String> r : pool.invokeAll(jobs)) {
                seen.add(r.get());
            }
            pool.shutdown();
            assertEquals(400, seen.size());
            assertTrue(seen.iterator().next().matches("GB-\\d{3,}"), "format");
        });

        test("database: orders survive a restart", () -> {
            Path dir = tempDir();
            FileDatabase db = new FileDatabase(dir);
            MenuService menu = new MenuService(db);
            OrderService first = new OrderService(menu, db, 1, 1, 0);
            Order o = first.place("Meera", List.of(new LineRequest("B01", 2), new LineRequest("S01", 1)));

            OrderService second = new OrderService(new MenuService(db), db, 1, 1, 0);
            Order loaded = second.get(o.getToken());
            assertEquals("Meera", loaded.getStudentName());
            assertEquals(o.getTotal(), loaded.getTotal());
            assertEquals(OrderStatus.PLACED, loaded.getStatus());
        });

        test("promo codes: discount is applied, minimum is enforced, bad code rolls the stock back", () -> {
            Fixture f = new Fixture();
            int before = f.menu.find("M01").orElseThrow().getStock();
            Order o = f.orders.place("Aarav", List.of(new LineRequest("M01", 2)), "COUNTER", Map.of(), "grab10");
            assertEquals(140.0, o.getSubtotal());
            assertEquals(14.0, o.getDiscount());
            assertEquals(126.0, o.getTotal());
            assertEquals("GRAB10", o.getPromoCode());
            assertThrows(InvalidOrderException.class, () ->
                    f.orders.place("Aarav", List.of(new LineRequest("M01", 2)), "COUNTER", Map.of(), "CAMPUS20"));
            assertThrows(InvalidOrderException.class, () ->
                    f.orders.place("Aarav", List.of(new LineRequest("M01", 2)), "COUNTER", Map.of(), "NOSUCH"));
            assertEquals(before - 2, f.menu.find("M01").orElseThrow().getStock());   // only the first order kept its portions
        });

        test("payments: UPI, card and wallet are checked, a refused payment gives the portions back", () -> {
            Fixture f = new Fixture();
            int before = f.menu.find("B01").orElseThrow().getStock();
            List<LineRequest> cart = List.of(new LineRequest("B01", 1));

            Order upi = f.orders.place("Riya", cart, "UPI", Map.of("upiId", "riya@okbank"), "");
            assertEquals("PAID", upi.getPaymentStatus());
            assertTrue(upi.getPaymentRef().startsWith("PAY-"), "receipt reference");

            Map<String, String> card = Map.of("cardNumber", "4242 4242 4242 4242", "expiry", "12/40", "cvv", "123", "cardName", "Riya Sharma");
            assertEquals("PAID", f.orders.place("Riya", cart, "CARD", card, "").getPaymentStatus());
            assertEquals("PAID", f.orders.place("Riya", cart, "WALLET", Map.of("wallet", "PAYTM"), "").getPaymentStatus());
            assertEquals("PAY_AT_COUNTER", f.orders.place("Riya", cart, "COUNTER", Map.of(), "").getPaymentStatus());
            int afterGood = f.menu.find("B01").orElseThrow().getStock();
            assertEquals(before - 4, afterGood);

            assertThrows(PaymentException.class, () -> f.orders.place("Riya", cart, "UPI", Map.of("upiId", "not-an-id"), ""));
            assertThrows(PaymentException.class, () -> f.orders.place("Riya", cart, "UPI", Map.of("upiId", "riya@fail"), ""));
            assertThrows(PaymentException.class, () -> f.orders.place("Riya", cart, "CARD",
                    Map.of("cardNumber", "4242424242424241", "expiry", "12/40", "cvv", "123", "cardName", "Riya"), ""));   // fails Luhn
            assertThrows(PaymentException.class, () -> f.orders.place("Riya", cart, "CARD",
                    Map.of("cardNumber", "4000000000000002", "expiry", "12/40", "cvv", "123", "cardName", "Riya"), ""));   // bank decline
            assertThrows(PaymentException.class, () -> f.orders.place("Riya", cart, "CARD",
                    Map.of("cardNumber", "4242424242424242", "expiry", "01/20", "cvv", "123", "cardName", "Riya"), ""));   // expired
            assertThrows(PaymentException.class, () -> f.orders.place("Riya", cart, "BITCOIN", Map.of(), ""));
            assertEquals(afterGood, f.menu.find("B01").orElseThrow().getStock());   // refused payments kept nothing
        });

        test("database: payment receipt and promo survive a restart, old records still load", () -> {
            Path dir = tempDir();
            FileDatabase db = new FileDatabase(dir);
            OrderService first = new OrderService(new MenuService(db), db, 1, 1, 0);
            Order o = first.place("Meera", List.of(new LineRequest("M01", 2)), "UPI", Map.of("upiId", "meera@okbank"), "GRAB10");

            OrderService second = new OrderService(new MenuService(db), db, 1, 1, 0);
            Order loaded = second.get(o.getToken());
            assertEquals("UPI", loaded.getPaymentMethod());
            assertEquals(o.getPaymentRef(), loaded.getPaymentRef());
            assertEquals(14.0, loaded.getDiscount());
            assertEquals(126.0, loaded.getTotal());

            // an order saved by the old version (8 fields, no payment) is read as "pay at the counter"
            Files.writeString(dir.resolve("orders.db"),
                    "GB-900|Old Timer|PLACED|1700000000000|0|0|0|B01~Masala Chai~Beverages~12.0~1~2\n");
            OrderService third = new OrderService(new MenuService(db), db, 1, 1, 0);
            assertEquals("PAY_AT_COUNTER", third.get("GB-900").getPaymentStatus());
        });


        // =================================================================== JDBC

        section("JDBC: schema, CRUD, transactions, security");

        test("jdbc: menu CRUD round trip keeps the subclass, the days and the variant", () -> {
            JdbcDatabase db = JdbcDatabase.sqlite(tempDir().resolve("t.db"));
            MenuItem snack = new Snack("S50", "Test Roll", 33.5, 12, "x", "tasty", EnumSet.of(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), 3);
            db.saveMenuItem(snack);                                     // INSERT
            db.saveMenuItem(new Beverage("B50", "Test Tea", 10, 9, "x", "hot", EnumSet.allOf(DayOfWeek.class), true));

            List<MenuItem> loaded = db.loadMenu();                      // SELECT + object mapping
            assertEquals(2, loaded.size());
            MenuItem back = loaded.stream().filter(i -> i.getId().equals("S50")).findFirst().orElseThrow();
            assertTrue(back instanceof Snack, "rebuilt as a Snack");
            assertEquals(33.5, back.getPrice());
            assertEquals(3, back.getVariant());
            assertEquals(EnumSet.of(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), back.getDays());

            db.saveMenuItem(new Snack("S50", "Test Roll XL", 40, 12, "x", "bigger", EnumSet.of(DayOfWeek.SUNDAY), 1));   // UPDATE
            MenuItem changed = db.loadMenu().stream().filter(i -> i.getId().equals("S50")).findFirst().orElseThrow();
            assertEquals("Test Roll XL", changed.getName());
            assertEquals(EnumSet.of(DayOfWeek.SUNDAY), changed.getDays());
            assertEquals(2, db.loadMenu().size());                      // update did not create a second row

            assertTrue(db.deleteMenuItem("S50"), "deleted");            // DELETE
            assertTrue(!db.deleteMenuItem("S50"), "second delete finds nothing");
            assertEquals(1, db.loadMenu().size());
        });

        test("jdbc: orders, payment receipt and status changes survive a restart", () -> {
            Path file = tempDir().resolve("t.db");
            JdbcDatabase db = JdbcDatabase.sqlite(file);
            OrderService first = new OrderService(new MenuService(db), db, 1, 1, 0);
            first.setAutoMode(false);
            Order o = first.place("Meera", List.of(new LineRequest("M01", 2), new LineRequest("B01", 1)), "UPI",
                    Map.of("upiId", "meera@okbank"), "GRAB10");
            first.advance(o.getToken());                                // PLACED -> PREPARING, saved with UPDATE

            JdbcDatabase reopened = JdbcDatabase.sqlite(file);           // a brand-new connection pool = a restart
            Order loaded = reopened.loadOrders().stream().filter(x -> x.getToken().equals(o.getToken())).findFirst().orElseThrow();
            assertEquals("Meera", loaded.getStudentName());
            assertEquals(2, loaded.getLines().size());
            assertEquals("M01", loaded.getLines().get(0).getItemId());   // line order is kept
            assertEquals(o.getPaymentRef(), loaded.getPaymentRef());
            assertEquals(o.getTotal(), loaded.getTotal());
            assertEquals(OrderStatus.PREPARING, loaded.getStatus());
        });

        test("jdbc: a failing statement rolls the whole transaction back", () -> {
            JdbcDatabase db = JdbcDatabase.sqlite(tempDir().resolve("t.db"));
            OrderLine good = new OrderLine("B01", "Masala Chai", "Beverages", 12, 1, 2);
            OrderLine bad = new OrderLine("S01", "Samosa", "Snacks", 20, 0, 3);       // qty 0 violates CHECK (qty BETWEEN 1 AND 10)
            Order broken = new Order("GB-777", "Test Student", List.of(good, bad));
            assertThrows(DatabaseException.class, () -> db.saveOrder(broken));
            assertEquals(0, db.loadOrders().size());                    // the customer_order row was rolled back too
            db.saveOrder(new Order("GB-778", "Test Student", List.of(good)));
            assertEquals(1, db.loadOrders().size());
        });

        test("jdbc: PreparedStatement stops SQL injection, string concatenation does not", () -> {
            JdbcDatabase db = JdbcDatabase.sqlite(tempDir().resolve("t.db"));
            db.saveOrder(new Order("GB-801", "Riya Sharma", List.of(new OrderLine("B01", "Chai", "Beverages", 12, 1, 2))));
            db.saveOrder(new Order("GB-802", "Aarav Mehta", List.of(new OrderLine("B01", "Chai", "Beverages", 12, 1, 2))));
            String attack = "nobody' OR '1'='1";
            assertEquals(2, db.findStudentsUnsafe(attack).size());       // the attack works on the unsafe version
            assertEquals(0, db.findStudentsSafe(attack).size());         // and is just a harmless value on the safe one
            assertEquals(1, db.findStudentsSafe("Riya Sharma").size());
        });

        test("jdbc: stock, feedback and the foreign key between feedback and orders", () -> {
            JdbcDatabase db = JdbcDatabase.sqlite(tempDir().resolve("t.db"));
            MenuItem chai = new Beverage("B01", "Chai", 12, 100, "x", "d", EnumSet.allOf(DayOfWeek.class), true);
            db.saveMenuItem(chai);
            java.time.LocalDate today = java.time.LocalDate.now();
            db.saveStock(today, Map.of("B01", 42));
            db.saveStock(today, Map.of("B01", 41));                       // second save updates, does not duplicate
            assertEquals(Map.of("B01", 41), db.loadStock(today));
            assertEquals(Map.of(), db.loadStock(today.minusDays(1)));

            db.saveOrder(new Order("GB-900", "Kabir Rao", List.of(new OrderLine("B01", "Chai", "Beverages", 12, 1, 2))));
            db.saveFeedback(new Feedback("GB-900", 4, "good", 1L));
            assertEquals(4, db.loadFeedback().get(0).rating());
            assertThrows(DatabaseException.class, () -> db.saveFeedback(new Feedback("GB-NOPE", 5, "", 1L)));
            assertThrows(DatabaseException.class, () -> db.saveFeedback(new Feedback("GB-900", 9, "", 1L)));   // CHECK rating 1..5
        });

        test("jdbc: schema.sql in the project folder matches the tables created by the code", () -> {
            String file = Files.readString(Path.of("schema.sql")).replaceAll("\\s+", " ").toLowerCase();
            for (String ddl : Schema.TABLES) {
                String name = ddl.replaceAll("(?s).*?EXISTS\\s+(\\w+).*", "$1").toLowerCase();
                assertTrue(file.contains("create table if not exists " + name), "schema.sql lacks table " + name);
            }
        });

        test("jdbc: the whole order flow works on the SQL database, 40 buyers cannot oversell 25 portions", () -> {
            JdbcDatabase db = JdbcDatabase.sqlite(tempDir().resolve("t.db"));
            MenuService menu = new MenuService(db);
            OrderService orders = new OrderService(menu, db, 1, 1, 0);
            orders.setAutoMode(false);
            MenuItem chai = menu.find("B01").orElseThrow();
            chai.setStock(25);
            ExecutorService pool = Executors.newFixedThreadPool(8);
            List<Callable<Boolean>> jobs = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                jobs.add(() -> {
                    try {
                        orders.place("Buyer", List.of(new LineRequest("B01", 1)));
                        return true;
                    } catch (OutOfStockException e) {
                        return false;
                    }
                });
            }
            int ok = 0;
            for (Future<Boolean> r : pool.invokeAll(jobs)) {
                if (r.get()) ok++;
            }
            pool.shutdown();
            assertEquals(25, ok);
            assertEquals(25, db.loadOrders().size());
            assertEquals(0, new MenuService(db).find("B01").orElseThrow().getStock());     // stock was persisted
        });

        test("jdbc: SQL reports run and a backup is a real, readable copy", () -> {
            Path dir = tempDir();
            JdbcDatabase db = JdbcDatabase.sqlite(dir.resolve("t.db"));
            MenuService menu = new MenuService(db);
            SeedData.seedIfEmpty(db, menu);
            Map<String, Object> report = db.sqlReport();
            assertEquals(3, ((List<?>) report.get("reports")).size());
            BackupService backups = new BackupService(dir.resolve("backups"));
            BackupService.BackupInfo info = backups.backup(db);
            assertTrue(info.bytes() > 10_000, "backup is not empty");
            JdbcDatabase copy = JdbcDatabase.sqlite(dir.resolve("backups").resolve(info.name()));
            assertEquals(db.loadOrders().size(), copy.loadOrders().size());
            assertEquals(1, backups.list().size());
        });

        // =================================================================== streams, generics, collections

        section("Streams, generics and collections");

        test("generics: Page cuts a list with skip/limit and corrects bad page numbers", () -> {
            List<Integer> all = java.util.stream.IntStream.rangeClosed(1, 12).boxed().toList();
            Page<Integer> p2 = Page.of(all, 2, 5);
            assertEquals(List.of(6, 7, 8, 9, 10), p2.items());
            assertEquals(3, p2.totalPages());
            assertTrue(p2.hasNext(), "has next");
            assertEquals(List.of(11, 12), Page.of(all, 99, 5).items());          // too high -> last page
            assertEquals(List.of(1, 2, 3, 4, 5), Page.of(all, -4, 5).items());   // too low -> first page
            assertEquals(1, Page.of(List.<Integer>of(), 1, 5).totalPages());
            assertEquals(List.of("6", "7"), Page.of(all, 2, 5).map(String::valueOf).items().subList(0, 2));
        });

        test("generics: Lists.topN, maxOf, sumBy and groupBy work for any element type", () -> {
            List<MenuItem> menu = SeedData.defaultMenu();
            List<MenuItem> top = Lists.topN(menu, Comparator.comparingDouble(MenuItem::getPrice).reversed(), 2);
            assertEquals("Chicken Biryani", top.get(0).getName());
            assertEquals(2, top.size());
            assertEquals("Veg Thali", Lists.maxOf(menu).orElseThrow().getName());     // natural order = by name
            assertEquals("Z", Lists.maxOf(List.of("A", "Z", "M")).orElseThrow());
            assertEquals(917.0, Lists.sumBy(menu, MenuItem::getPrice));
            assertEquals(4, Lists.groupBy(menu, MenuItem::getCategory).size());
            assertEquals(6, Lists.groupBy(menu, MenuItem::getCategory).get("Meals").size());
        });

        test("streams: menu filter combines day, category and search with Predicate.and", () -> {
            MenuService menu = new MenuService(new FileDatabase(tempDir()));
            List<MenuItem> sundaySnacks = menu.menuFor(DayOfWeek.SUNDAY, "paneer", "snacks");
            assertEquals(1, sundaySnacks.size());
            assertEquals("S06", sundaySnacks.get(0).getId());
            assertEquals(0, menu.menuFor(DayOfWeek.WEDNESDAY, "paneer", "Snacks").size());     // Paneer Roll not on Wednesday
            List<MenuItem> all = menu.menuFor(DayOfWeek.MONDAY, null, null);
            assertEquals("Meals", all.get(0).getCategory());                                   // sections come first
            assertTrue(all.get(0).compareTo(all.get(1)) < 0, "alphabetical inside a section");
        });

        test("streams: order history is filtered, newest first and paged", () -> {
            Fixture f = new Fixture();
            for (int i = 0; i < 7; i++) {
                f.orders.place("Riya Sharma", List.of(new LineRequest("B01", 1)));
            }
            f.orders.place("Dev Patel", List.of(new LineRequest("B01", 1)));
            Page<Order> page1 = f.orders.history("riya sharma", 1, 3);
            assertEquals(7L, page1.total());
            assertEquals(3, page1.totalPages());
            assertEquals(3, page1.items().size());
            assertTrue(page1.items().get(0).getPlacedAt() >= page1.items().get(2).getPlacedAt(), "newest first");
            assertEquals(1, f.orders.history("riya sharma", 3, 3).items().size());
            assertThrows(ValidationException.class, () -> f.orders.history("12345", 1, 3));
        });

        test("streams: analytics totals, best sellers and ratings are computed correctly", () -> {
            Fixture f = new Fixture();
            f.orders.place("Aarav", List.of(new LineRequest("B01", 2), new LineRequest("S01", 1)));     // 24 + 20
            Order second = f.orders.place("Diya", List.of(new LineRequest("B01", 3)), "COUNTER", Map.of(), "");   // 36
            f.orders.advance(second.getToken());
            f.orders.advance(second.getToken());
            f.orders.advance(second.getToken());                                                        // collected
            FeedbackService feedback = new FeedbackService(f.orders, f.db);
            feedback.submit(second.getToken(), 4, "ok");
            Map<String, Object> a = new AnalyticsService(f.orders, feedback).today();
            assertEquals(80.0, a.get("revenue"));
            assertEquals(2, a.get("orders"));
            assertEquals(6, a.get("itemsSold"));
            assertEquals(2L, a.get("uniqueStudents"));
            Map<?, ?> topFirst = (Map<?, ?>) ((List<?>) a.get("topItems")).get(0);
            assertEquals("Masala Chai", topFirst.get("name"));
            assertEquals(5, topFirst.get("qty"));
            assertEquals(4.0, a.get("ratingAverage"));
            assertTrue(a.get("heatmap") instanceof int[][], "heat map is a 2-D array");
            IntSummaryStatistics chai = feedback.byDish(f.orders.allOrders()).get("B01");
            assertEquals(1L, chai.getCount());
        });

        test("collections: Order is Comparable (first come first served) and the waiting queue honours it", () -> {
            Fixture f = new Fixture();
            Order a = f.orders.place("Aarav", List.of(new LineRequest("B01", 1)));
            Order b = f.orders.place("Diya", List.of(new LineRequest("B01", 1)));
            assertTrue(a.compareTo(b) < 0, "a was placed first");
            List<Order> sorted = new ArrayList<>(List.of(b, a));
            java.util.Collections.sort(sorted);
            assertEquals(a, sorted.get(0));
            assertEquals(1, f.orders.queueInfo(a.getToken()).get("position"));
        });

        // =================================================================== concurrency

        section("Threads and inter-thread communication");

        test("wait/notify: a BoundedBuffer(1) hands 200 items over in order and makes the producer wait", () -> {
            BoundedBuffer<Integer> buffer = new BoundedBuffer<>(1);
            List<Integer> received = new ArrayList<>();
            Thread consumer = new Thread(() -> {
                try {
                    for (int i = 0; i < 200; i++) received.add(buffer.take());
                } catch (InterruptedException ignored) { }
            });
            Thread producer = new Thread(() -> {
                try {
                    for (int i = 0; i < 200; i++) buffer.put(i);
                } catch (InterruptedException ignored) { }
            });
            producer.start();
            Thread.sleep(100);                                           // nobody consumes yet: the buffer is full
            assertEquals(1, buffer.size());
            assertEquals(Thread.State.WAITING, producer.getState());     // producer is parked inside wait()
            consumer.start();
            producer.join(5000);
            consumer.join(5000);
            assertEquals(200, received.size());
            for (int i = 0; i < 200; i++) assertEquals(i, received.get(i));
            assertTrue(!buffer.offer(1) || buffer.size() == 1, "offer never blocks");
        });

        test("threads: a cook thread is interrupted, requeues its order and ends (join)", () -> {
            Fixture f = new Fixture();
            f.orders.setAutoMode(true);
            Order o = f.orders.place("Aarav", List.of(new LineRequest("M01", 1)));
            KitchenService kitchen = new KitchenService(f.orders);
            kitchen.start(1);
            long end = System.currentTimeMillis() + 3000;
            while (f.orders.get(o.getToken()).getStatus() != OrderStatus.PREPARING && System.currentTimeMillis() < end) {
                Thread.sleep(20);
            }
            assertEquals(OrderStatus.PREPARING, f.orders.get(o.getToken()).getStatus());
            String state = kitchen.cookStates().get(0).get("state").toString();
            assertEquals("TIMED_WAITING", state);                         // sleeping while "cooking"
            kitchen.stop();                                               // interrupt + join
            assertEquals(OrderStatus.PLACED, f.orders.get(o.getToken()).getStatus());    // put back, not lost
        });

        test("announcements: order events travel through the buffer to the consumer thread and the log file", () -> {
            Path dir = tempDir();
            EventLog log = new EventLog(dir.resolve("grabit.log"));
            AnnouncementService announcer = new AnnouncementService(log);
            Fixture f = new Fixture();
            f.orders.addListener(announcer::onOrderEvent);
            announcer.start();
            Order o = f.orders.place("Aarav Mehta", List.of(new LineRequest("B01", 1)));
            f.orders.advance(o.getToken());
            f.orders.advance(o.getToken());                               // READY
            long end = System.currentTimeMillis() + 3000;
            while (announcer.getDelivered() < 3 && System.currentTimeMillis() < end) Thread.sleep(20);
            assertEquals(3, announcer.getDelivered());
            assertTrue(announcer.recent(5).get(0).message().contains("ready"), "newest message is the ready call");
            assertTrue(log.tail(10).stream().anyMatch(l -> l.contains("ready at the counter")), "written to the log file");
            assertEquals(2, log.tail(2).size());
            announcer.stop();
            assertEquals("TERMINATED", announcer.threadState());
        });

        // =================================================================== files

        section("File handling: byte streams, character streams, StreamTokenizer, CSV");

        test("csv: quotes, commas and formula characters are escaped and read back unchanged", () -> {
            String line = CsvService.formatRow(List.of("a,b", "say \"hi\"", 12.5, "=SUM(A1)", ""));
            assertEquals("\"a,b\",\"say \"\"hi\"\"\",12.5,'=SUM(A1),", line);
            List<String> cells = CsvService.parseLine("\"a,b\",\"say \"\"hi\"\"\",12.5,x,");
            assertEquals(List.of("a,b", "say \"hi\"", "12.5", "x", ""), cells);
            assertThrows(ValidationException.class, () -> CsvService.parseLine("\"never closed,1"));
        });

        test("csv: menu import keeps good rows, reports bad rows with their line numbers", () -> {
            String csv = String.join("\n",
                    "id,name,category,price,stock,emoji,description,days,variant",
                    "S30,Cheese Roll,Snacks,50,20,,\"Hot, cheesy\",MON|WED,2",
                    "S31,Free Roll,Snacks,-1,20,,,ALL,0",
                    "Q,Short Id,Snacks,10,5,,,ALL,0",
                    "D30,Kheer,Desserts,25,15,,,Funday,0",
                    "");
            CsvService.ImportResult<MenuItem> r = CsvService.readMenu(new StringReader(csv));
            assertEquals(1, r.accepted().size());
            assertEquals(3, r.errors().size());
            assertTrue(r.errors().get(0).startsWith("Line 3:"), r.errors().get(0));
            assertTrue(r.errors().get(2).startsWith("Line 5:") && r.errors().get(2).contains("Funday"), r.errors().get(2));
            MenuItem roll = r.accepted().get(0);
            assertEquals("Hot, cheesy", roll.getDescription());
            assertEquals(EnumSet.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), roll.getDays());
            assertEquals(2, roll.getVariant());
        });

        test("csv: a dish id that appears twice in one file is rejected (HashSet.add returns false)", () -> {
            String csv = "id,name,category,price,stock,emoji,description,days,variant\nS40,One,Snacks,10,5,,,ALL,0\nS40,Two,Snacks,12,5,,,ALL,0\n";
            CsvService.ImportResult<MenuItem> r = CsvService.readMenu(new StringReader(csv));
            assertEquals(1, r.accepted().size());
            assertTrue(r.errors().get(0).startsWith("Line 3:") && r.errors().get(0).contains("twice"), r.errors().get(0));
        });

        test("csv: exporting then importing the whole menu gives the same dishes (files, FileWriter/FileReader)", () -> {
            Path file = tempDir().resolve("menu.csv");
            List<MenuItem> menu = SeedData.defaultMenu();
            CsvService.exportMenu(file, menu);
            CsvService.ImportResult<MenuItem> r = CsvService.readMenu(new java.io.FileReader(file.toFile(), java.nio.charset.StandardCharsets.UTF_8));
            assertEquals(0, r.errors().size());
            assertEquals(menu.size(), r.accepted().size());
            for (int i = 0; i < menu.size(); i++) {
                assertEquals(menu.get(i).getName(), r.accepted().get(i).getName());
                assertEquals(menu.get(i).getDays(), r.accepted().get(i).getDays());
                assertEquals(menu.get(i).getClass(), r.accepted().get(i).getClass());
            }
        });

        test("StreamTokenizer: quick-order text becomes cart lines, in several styles", () -> {
            List<MenuItem> menu = SeedData.defaultMenu();
            QuickOrderParser.Result r = QuickOrderParser.parse("2 masala chai, samosa x3 and 1 veg thali", menu);
            assertEquals(3, r.lines().size());
            assertEquals("B01", r.lines().get(0).itemId());
            assertEquals(2, r.lines().get(0).qty());
            assertEquals(3, r.lines().get(1).qty());
            assertEquals("M01", r.lines().get(2).itemId());
            assertEquals(0, r.problems().size());

            assertEquals(5, QuickOrderParser.parse("chai 2 + chai 3", menu).lines().get(0).qty());          // duplicates merge
            assertEquals(2, QuickOrderParser.parse("Fries\nMaggi\n", menu).lines().size());                  // one item per line
            QuickOrderParser.Result bad = QuickOrderParser.parse("50 chai, 1 dragon burger", menu);
            assertEquals(10, bad.lines().get(0).qty());                                                      // capped at 10
            assertEquals(2, bad.problems().size());
            assertEquals(0, QuickOrderParser.parse("", menu).lines().size());
            assertEquals(0, QuickOrderParser.parse(null, menu).lines().size());
        });

        test("byte streams: BackupService.copy is byte-for-byte identical, even for binary data", () -> {
            Path dir = tempDir();
            byte[] data = new byte[20_000];
            new java.util.Random(1).nextBytes(data);
            Files.write(dir.resolve("a.bin"), data);
            long copied = BackupService.copy(dir.resolve("a.bin"), dir.resolve("b.bin"));
            assertEquals(20_000L, copied);
            assertTrue(java.util.Arrays.equals(data, Files.readAllBytes(dir.resolve("b.bin"))), "same bytes");
            assertThrows(java.io.IOException.class, () -> BackupService.copy(dir.resolve("missing.bin"), dir.resolve("c.bin")));
        });

        test("character streams: receipts are written to and read from a text file", () -> {
            Path dir = tempDir();
            ReceiptWriter writer = new ReceiptWriter(dir.resolve("receipts"), "Test College");
            Order o = new Order("GB-555", "Riya Sharma", List.of(new OrderLine("B01", "Masala Chai", "Beverages", 12, 2, 2)),
                    "UPI", "PAID", "PAY-ABC12345", "GRAB10", 2.4);
            Path file = writer.write(o);
            String text = writer.read(file);
            assertTrue(text.contains("TEST COLLEGE"), "college name");
            assertTrue(text.contains("GB-555") && text.contains("Riya Sharma"), "token and name");
            assertTrue(text.contains("2 x Masala Chai") && text.contains("21.60"), "line and total");
            assertTrue(text.contains("PAY-ABC12345"), "payment reference");
        });

        test("text-file database: menu CSV and feedback survive a restart; saveOrder replaces one line", () -> {
            Path dir = tempDir();
            FileDatabase db = new FileDatabase(dir);
            MenuService menu = new MenuService(db);                       // first start stores the default menu
            menu.add(new Dessert("D77", "Test Kheer", 25, 10, "x", "sweet", EnumSet.allOf(DayOfWeek.class)));
            assertEquals(20, new MenuService(new FileDatabase(dir)).all().size());
            OrderService svc = new OrderService(menu, db, 1, 1, 0);
            svc.setAutoMode(false);
            Order a = svc.place("Aarav", List.of(new LineRequest("B01", 1)));
            Order b = svc.place("Diya", List.of(new LineRequest("B01", 1)));
            svc.advance(a.getToken());
            List<Order> stored = db.loadOrders();
            assertEquals(2, stored.size());
            assertEquals(OrderStatus.PREPARING, stored.get(0).getStatus());
            assertEquals(OrderStatus.PLACED, stored.get(1).getStatus());
            db.saveFeedback(new Feedback(a.getToken(), 5, "nice | pipe", 7L));
            assertEquals("nice / pipe", db.loadFeedback().get(0).comment());
        });

        // =================================================================== menu admin, feedback, staff

        section("Menu admin, ratings, staff sign-in");

        test("menu admin: add, duplicate id, update keeps stock, remove, bulk import", () -> {
            MenuService menu = new MenuService(new FileDatabase(tempDir()));
            MenuItem item = MenuItemFactoryHelper.snack("S88", "Corn Chaat", 30, 20);
            menu.add(item);
            assertThrows(ValidationException.class, () -> menu.add(MenuItemFactoryHelper.snack("S88", "Again", 30, 20)));
            item.reserve(5);                                              // 15 left today
            MenuItem edited = MenuItemFactoryHelper.snack("S88", "Corn Chaat Large", 45, 30);
            menu.update(edited, null);
            assertEquals(15, menu.find("S88").orElseThrow().getStock());  // today's remaining portions are kept
            menu.update(MenuItemFactoryHelper.snack("S88", "Corn Chaat Large", 45, 30), 7);
            assertEquals(7, menu.find("S88").orElseThrow().getStock());
            assertThrows(GrabItException.class, () -> menu.update(MenuItemFactoryHelper.snack("S99", "Nope", 10, 1), null));
            menu.remove("S88");
            assertTrue(menu.find("S88").isEmpty(), "removed");
            assertThrows(GrabItException.class, () -> menu.remove("S88"));
            int[] counts = menu.importItems(List.of(MenuItemFactoryHelper.snack("S88", "Corn Chaat", 30, 20),
                    MenuItemFactoryHelper.snack("S01", "Samosa Deluxe", 25, 80)));
            assertEquals(1, counts[0]);
            assertEquals(1, counts[1]);
        });

        test("ratings: only collected orders, once each, 1 to 5 stars", () -> {
            Fixture f = new Fixture();
            FeedbackService feedback = new FeedbackService(f.orders, f.db);
            Order o = f.orders.place("Aarav", List.of(new LineRequest("B01", 1)));
            assertThrows(InvalidOrderException.class, () -> feedback.submit(o.getToken(), 5, ""));   // not collected yet
            f.orders.advance(o.getToken());
            f.orders.advance(o.getToken());
            f.orders.advance(o.getToken());
            assertThrows(ValidationException.class, () -> feedback.submit(o.getToken(), 6, ""));
            assertThrows(ValidationException.class, () -> feedback.submit(o.getToken(), "many", ""));
            feedback.submit(o.getToken(), 5, "  great   chai ");
            assertEquals("great chai", feedback.find(o.getToken()).orElseThrow().comment());
            assertThrows(InvalidOrderException.class, () -> feedback.submit(o.getToken(), 4, ""));   // only once
            assertEquals(1L, new FeedbackService(f.orders, f.db).overall().getCount());              // saved in the database
        });

        test("staff sign-in: right PIN gives a session, wrong PINs lock sign-in, logout ends the session", () -> {
            StaffAuth auth = new StaffAuth("4321");
            assertThrows(GrabItException.class, () -> auth.require("not-a-token"));
            String token = auth.login(" 4321 ");
            auth.require(token);
            assertTrue(auth.isValid(token), "valid");
            auth.logout(token);
            assertTrue(!auth.isValid(token), "logged out");
            for (int i = 0; i < 5; i++) {
                try {
                    auth.login("0000");
                } catch (GrabItException e) {
                    assertEquals(401, e.getStatusCode());
                }
            }
            GrabItException locked = null;
            try {
                auth.login("4321");                                       // even the right PIN is refused while locked
            } catch (GrabItException e) {
                locked = e;
            }
            assertTrue(locked != null && locked.getStatusCode() == 429, "locked out");
        });

        test("menu item validation: ids, categories, prices and days are checked", () -> {
            Map<String, Object> ok = new java.util.HashMap<>(Map.of("id", "m20", "name", "  Paneer   Tikka ", "category", "meals",
                    "price", 85, "stock", "30", "days", List.of("MON", "tuesday")));
            MenuItem item = com.grabit.model.MenuItemFactory.fromInput(ok);
            assertEquals("M20", item.getId());
            assertEquals("Paneer Tikka", item.getName());
            assertEquals(2, item.getDays().size());
            for (Map.Entry<String, Object> bad : Map.<String, Object>of("price", 0, "stock", 4.5, "category", "Pizza",
                    "id", "ab", "days", "").entrySet()) {
                Map<String, Object> copy = new java.util.HashMap<>(ok);
                copy.put(bad.getKey(), bad.getValue());
                assertThrows(ValidationException.class, () -> com.grabit.model.MenuItemFactory.fromInput(copy));
            }
        });

        // =================================================================== HTTP

        section("Web API (real HTTP calls against a running server)");

        test("web: public pages work, staff pages need a PIN, errors have the right status codes", () -> {
            Path dir = tempDir();
            Files.writeString(dir.resolve("index.html"), "<h1>hi</h1>");
            JdbcDatabase db = JdbcDatabase.sqlite(dir.resolve("t.db"));
            MenuService menu = new MenuService(db);
            OrderService orders = new OrderService(menu, db, 1, 1, 0);
            orders.setAutoMode(false);
            FeedbackService feedback = new FeedbackService(orders, db);
            EventLog log = new EventLog(dir.resolve("log.txt"));
            AnnouncementService announcer = new AnnouncementService(log);
            orders.addListener(announcer::onOrderEvent);
            announcer.start();
            AppContext app = new AppContext("Test College", db, menu, orders, new KitchenService(orders),
                    new AnalyticsService(orders, feedback), feedback, announcer, new StaffAuth("1234"),
                    new BackupService(dir.resolve("b")), new ReceiptWriter(dir.resolve("r"), "Test College"), log, dir.resolve("x"));
            WebServer server = new WebServer(0, dir, app);
            server.start();
            try {
                String base = "http://localhost:" + server.port();
                HttpClient http = HttpClient.newHttpClient();
                assertEquals(200, send(http, "GET", base + "/", null, null).statusCode());
                assertEquals(404, send(http, "GET", base + "/nothing.js", null, null).statusCode());
                assertEquals(404, send(http, "GET", base + "/%2e%2e/%2e%2e/etc/passwd", null, null).statusCode());
                assertTrue(send(http, "GET", base + "/api/info", null, null).body().contains("Test College"), "info");
                assertEquals(200, send(http, "GET", base + "/api/menu?q=chai", null, null).statusCode());
                assertEquals(400, send(http, "GET", base + "/api/menu?day=FUNDAY", null, null).statusCode());
                assertEquals(404, send(http, "GET", base + "/api/nothing", null, null).statusCode());

                assertEquals(401, send(http, "GET", base + "/api/kitchen", null, null).statusCode());
                assertEquals(401, send(http, "GET", base + "/api/analytics", null, "bogus").statusCode());
                assertEquals(401, send(http, "GET", base + "/api/admin/menu", null, null).statusCode());
                assertEquals(401, send(http, "POST", base + "/api/staff/login", "{\"pin\":\"9999\"}", null).statusCode());
                HttpResponse<String> login = send(http, "POST", base + "/api/staff/login", "{\"pin\":\"1234\"}", null);
                assertEquals(200, login.statusCode());
                String token = ((Map<?, ?>) Json.parse(login.body())).get("token").toString();
                assertEquals(200, send(http, "GET", base + "/api/kitchen", null, token).statusCode());
                assertEquals(200, send(http, "GET", base + "/api/analytics", null, token).statusCode());
                assertTrue(send(http, "GET", base + "/api/admin/sql-report", null, token).body().contains("GROUP BY"), "sql report");

                String order = "{\"name\":\"riya sharma\",\"items\":[{\"id\":\"B01\",\"qty\":2}],\"payment\":{\"method\":\"UPI\",\"upiId\":\"riya@okbank\"}}";
                HttpResponse<String> placed = send(http, "POST", base + "/api/orders", order, null);
                assertEquals(200, placed.statusCode());
                String tokenNo = ((Map<?, ?>) Json.parse(placed.body())).get("token").toString();
                assertEquals(400, send(http, "POST", base + "/api/orders", order.replace("riya sharma", "R2D2"), null).statusCode());
                assertEquals(400, send(http, "POST", base + "/api/orders", "{\"name\":\"Riya\",\"items\":[]}", null).statusCode());
                assertEquals(400, send(http, "POST", base + "/api/orders", "not json", null).statusCode());
                menu.find("S01").orElseThrow().setStock(1);
                assertEquals(409, send(http, "POST", base + "/api/orders",
                        "{\"name\":\"Riya\",\"items\":[{\"id\":\"S01\",\"qty\":2}]}", null).statusCode());     // sold out -> 409
                assertEquals(404, send(http, "GET", base + "/api/orders/GB-999", null, null).statusCode());
                assertTrue(send(http, "GET", base + "/api/orders/" + tokenNo + "/receipt", null, null).body().contains("Riya Sharma"), "receipt");
                assertEquals(401, send(http, "GET", base + "/api/invoices", null, null).statusCode());      // bills are staff only
                assertTrue(send(http, "GET", base + "/api/invoices", null, token).body().contains(tokenNo), "invoice list");
                assertEquals(400, send(http, "POST", base + "/api/orders/" + tokenNo + "/feedback", "{\"rating\":5}", null).statusCode());   // not collected
                assertTrue(send(http, "GET", base + "/api/history?name=Riya%20Sharma", null, null).body().contains(tokenNo), "history");
                assertTrue(send(http, "POST", base + "/api/quick-order", "{\"text\":\"2 chai\"}", null).body().contains("B01"), "quick order");

                String csv = "id,name,category,price,stock,emoji,description,days,variant\nS70,Web Roll,Snacks,40,10,,,ALL,0\nbad,row\n";
                HttpResponse<String> imported = send(http, "POST", base + "/api/admin/import/menu", csv, token);
                assertEquals(200, imported.statusCode());
                assertTrue(imported.body().contains("\"imported\":1") && imported.body().contains("\"rejected\":1"), imported.body());
                assertEquals(200, send(http, "DELETE", base + "/api/admin/menu/S70", null, token).statusCode());
                assertEquals(404, send(http, "DELETE", base + "/api/admin/menu/S70", null, token).statusCode());
                assertTrue(send(http, "GET", base + "/api/admin/export/orders.csv", null, token).body().contains(tokenNo), "orders csv");
                assertEquals(200, send(http, "POST", base + "/api/admin/backup", "{}", token).statusCode());
            } finally {
                server.stop();
                announcer.stop();
            }
        });

        System.out.println();
        System.out.printf("%d passed, %d failed%n", passed, failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------ mini framework

    private static final class Fixture {
        final Database db;
        final MenuService menu;
        final OrderService orders;

        Fixture() throws Exception {
            this.db = new FileDatabase(tempDir());
            this.menu = new MenuService(db);
            this.orders = new OrderService(menu, db, 1, 1, 0);
            this.orders.setAutoMode(false);        // no cook threads here: we control the state ourselves
        }
    }

    /** Builds small MenuItem objects for the admin tests. */
    private static final class MenuItemFactoryHelper {
        static MenuItem snack(String id, String name, double price, int stock) {
            return new Snack(id, name, price, stock, "x", "d", EnumSet.allOf(DayOfWeek.class), 0);
        }
    }

    private static HttpResponse<String> send(HttpClient http, String method, String url, String body, String staffToken) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url));
        if (body == null) {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            b.method(method, HttpRequest.BodyPublishers.ofString(body));
        }
        if (staffToken != null) {
            b.header("X-Staff-Token", staffToken);
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void section(String title) {
        System.out.println();
        System.out.println(title);
    }

    private static Path tempDir() throws Exception {
        return Files.createTempDirectory("grabit-test");
    }

    private static void test(String name, TestBody body) {
        try {
            body.run();
            passed++;
            System.out.println("  PASS  " + name);
        } catch (Throwable t) {
            failed++;
            System.out.println("  FAIL  " + name + "  ->  " + t);
        }
    }

    private static void assertTrue(boolean condition, String what) {
        if (!condition) throw new AssertionError("expected true: " + what);
    }

    private static void assertEquals(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected <" + expected + "> but was <" + actual + ">");
        }
    }

    private static void assertThrows(Class<? extends Throwable> type, TestBody body) {
        try {
            body.run();
        } catch (Throwable t) {
            if (type.isInstance(t)) return;
            throw new AssertionError("expected " + type.getSimpleName() + " but got " + t);
        }
        throw new AssertionError("expected " + type.getSimpleName() + " but nothing was thrown");
    }
}
