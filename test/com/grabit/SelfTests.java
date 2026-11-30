package com.grabit;

import com.grabit.db.FileDatabase;
import com.grabit.exception.InvalidOrderException;
import com.grabit.exception.OutOfStockException;
import com.grabit.exception.PaymentException;
import com.grabit.exception.ValidationException;
import com.grabit.model.Beverage;
import com.grabit.model.MainCourse;
import com.grabit.model.MenuItem;
import com.grabit.model.Order;
import com.grabit.model.OrderStatus;
import com.grabit.model.Snack;
import com.grabit.service.MenuService;
import com.grabit.service.OrderService;
import com.grabit.service.OrderService.LineRequest;
import com.grabit.util.Json;
import com.grabit.util.TokenGenerator;
import com.grabit.util.Validator;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.util.ArrayList;
import java.util.EnumSet;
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

        System.out.println();
        System.out.printf("%d passed, %d failed%n", passed, failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------ mini framework

    private static final class Fixture {
        final MenuService menu;
        final OrderService orders;

        Fixture() throws Exception {
            FileDatabase db = new FileDatabase(tempDir());
            this.menu = new MenuService(db);
            this.orders = new OrderService(menu, db, 1, 1, 0);
            this.orders.setAutoMode(false);        // no cook threads here: we control the state ourselves
        }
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
