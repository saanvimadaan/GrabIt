package com.grabit.service;

import com.grabit.db.Database;
import com.grabit.model.MenuItem;
import com.grabit.model.Order;
import com.grabit.model.OrderLine;
import com.grabit.model.OrderStatus;
import com.grabit.util.TokenGenerator;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * First start only: fills the database with believable past orders so the analytics dashboard
 * has something to show. Delete the data/ folder to start from a clean, empty canteen.
 */
public final class SeedData {

    private static final String[] NAMES = {
        "Aarav", "Diya", "Kabir", "Meera", "Rohan", "Ananya", "Ishaan", "Saanvi", "Vihaan", "Priya",
        "Arjun", "Kavya", "Dev", "Nisha", "Harsh", "Tanvi", "Yash", "Simran", "Karan", "Riya"
    };

    /** Relative traffic per hour from 8 am to 8 pm: a small breakfast bump, a big lunch, an evening snack bump. */
    private static final int[] HOUR_WEIGHT = {4, 6, 5, 4, 12, 18, 10, 5, 5, 8, 6, 3, 1};

    private SeedData() { }

    public static void seedIfEmpty(Database db, MenuService menu) {
        if (!db.loadOrders().isEmpty()) {
            return;
        }
        Random random = new Random(42);                 // fixed seed: same demo data every time
        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = LocalDate.now();
        int currentHour = LocalTime.now().getHour();
        List<Order> history = new ArrayList<>();

        for (int back = 6; back >= 0; back--) {
            LocalDate date = today.minusDays(back);
            DayOfWeek dow = date.getDayOfWeek();
            List<MenuItem> menuOfDay = menu.menuFor(dow, null, null);
            int orderCount = 40 + random.nextInt(30);
            if (dow == DayOfWeek.SUNDAY) {
                orderCount /= 3;
            }
            if (back == 0) {
                orderCount = orderCount * Math.max(0, currentHour - 8) / 12;   // only the hours already gone
            }
            for (int n = 0; n < orderCount; n++) {
                int hour = pickHour(random, back == 0 ? currentHour : 21);
                if (hour < 0) {
                    continue;
                }
                List<OrderLine> lines = new ArrayList<>();
                int distinct = 1 + random.nextInt(3);
                for (int k = 0; k < distinct; k++) {
                    MenuItem item = menuOfDay.get(random.nextInt(menuOfDay.size()));
                    boolean duplicate = false;
                    for (OrderLine existing : lines) {
                        duplicate |= existing.getItemId().equals(item.getId());
                    }
                    if (duplicate) continue;
                    int qty = 1 + (random.nextInt(4) == 0 ? 1 : 0);
                    lines.add(new OrderLine(item.getId(), item.getName(), item.getCategory(),
                            item.getPrice(), qty, item.getPrepMinutes()));
                    if (back == 0) {
                        item.reserve(qty);               // keep today's stock consistent with today's sales
                    }
                }
                long placed = LocalDateTime.of(date, LocalTime.of(hour, random.nextInt(60)))
                        .atZone(zone).toInstant().toEpochMilli();
                Order probe = new Order("tmp", "tmp", lines);
                long started = placed + (1 + random.nextInt(3)) * 60_000L;
                long ready = started + (probe.getPrepMinutes() + random.nextInt(3)) * 60_000L;
                long collected = ready + (1 + random.nextInt(5)) * 60_000L;
                history.add(new Order(TokenGenerator.next(), NAMES[random.nextInt(NAMES.length)], lines,
                        OrderStatus.COLLECTED, placed, started, ready, collected));
            }
        }
        db.saveOrders(history);
        menu.persistStock();
    }

    /** Weighted random hour in [8, limit). Returns -1 when no hour is possible. */
    private static int pickHour(Random random, int limitExclusive) {
        int total = 0;
        for (int i = 0; i < HOUR_WEIGHT.length; i++) {
            if (8 + i < limitExclusive) total += HOUR_WEIGHT[i];
        }
        if (total == 0) return -1;
        int roll = random.nextInt(total);
        for (int i = 0; i < HOUR_WEIGHT.length; i++) {
            if (8 + i >= limitExclusive) continue;
            roll -= HOUR_WEIGHT[i];
            if (roll < 0) return 8 + i;
        }
        return -1;
    }
}
