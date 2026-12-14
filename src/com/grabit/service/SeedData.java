package com.grabit.service;

import com.grabit.db.Database;
import com.grabit.model.Beverage;
import com.grabit.model.Dessert;
import com.grabit.model.Feedback;
import com.grabit.model.MainCourse;
import com.grabit.model.MenuItem;
import com.grabit.model.Order;
import com.grabit.model.OrderLine;
import com.grabit.model.OrderStatus;
import com.grabit.model.Snack;
import com.grabit.util.TokenGenerator;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static java.time.DayOfWeek.FRIDAY;
import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.SATURDAY;
import static java.time.DayOfWeek.SUNDAY;
import static java.time.DayOfWeek.THURSDAY;
import static java.time.DayOfWeek.TUESDAY;
import static java.time.DayOfWeek.WEDNESDAY;

/**
 * First start only: stores the standard canteen menu and fills the database with believable past orders
 * (and a few star ratings) so the dashboard has something to show.
 * Delete the data/ folder to start from a clean canteen.
 */
public final class SeedData {

    private static final String[] NAMES = {
        "Aarav", "Diya", "Kabir", "Meera", "Rohan", "Ananya", "Ishaan", "Saanvi", "Vihaan", "Priya",
        "Arjun", "Kavya", "Dev", "Nisha", "Harsh", "Tanvi", "Yash", "Simran", "Karan", "Riya"
    };

    /** Relative traffic per hour from 8 am to 8 pm: a small breakfast bump, a big lunch, an evening snack bump. */
    private static final int[] HOUR_WEIGHT = {4, 6, 5, 4, 12, 18, 10, 5, 5, 8, 6, 3, 1};

    private static final String[] COMMENTS = {
        "Hot and fresh", "Tasty, will order again", "A bit salty", "Quick pickup, thank you", "Great value for money",
        "Portion could be bigger", "Loved it", "Perfect after the lab", "", "", ""
    };

    private static final Set<DayOfWeek> ALL = EnumSet.allOf(DayOfWeek.class);

    private SeedData() { }

    private static Set<DayOfWeek> on(DayOfWeek first, DayOfWeek... rest) {
        return EnumSet.of(first, rest);
    }

    /** The standard canteen menu. Objects of four different subclasses live in one List&lt;MenuItem&gt; (polymorphism). */
    public static List<MenuItem> defaultMenu() {
        List<MenuItem> menu = new ArrayList<>();
        // Meals
        menu.add(new MainCourse("M01", "Veg Thali", 70, 40, "🍛", "Dal, seasonal sabzi, rice, two rotis and salad", ALL));
        menu.add(new MainCourse("M02", "Rajma Chawal", 60, 35, "🍚", "Slow-cooked rajma over steamed rice", on(MONDAY, WEDNESDAY, FRIDAY, SUNDAY)));
        menu.add(new MainCourse("M03", "Chole Bhature", 65, 30, "🫓", "Spicy chole with two fluffy bhature", on(TUESDAY, THURSDAY, SATURDAY)));
        menu.add(new MainCourse("M04", "Paneer Butter Masala", 90, 25, "🧈", "Paneer in creamy tomato gravy with two rotis", on(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY)));
        menu.add(new MainCourse("M05", "Chicken Biryani", 110, 20, "🍗", "Dum-style biryani with raita", on(TUESDAY, THURSDAY, SATURDAY, SUNDAY), false));
        menu.add(new MainCourse("M06", "Egg Fried Rice", 70, 25, "🍳", "Wok-tossed rice with egg and veggies", on(MONDAY, WEDNESDAY, FRIDAY), false));
        // Snacks
        menu.add(new Snack("S01", "Samosa (2 pcs)", 20, 80, "🥟", "Crisp pastry with spiced potato filling", ALL, 1));
        menu.add(new Snack("S02", "Veg Burger", 45, 40, "🍔", "Aloo-tikki patty, cheese slice, mint mayo", ALL, 0));
        menu.add(new Snack("S03", "Masala Maggi", 35, 50, "🍜", "Street-style noodles with vegetables", ALL, 2));
        menu.add(new Snack("S04", "Veg Sandwich", 40, 40, "🥪", "Grilled with chutney and cheese", on(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY), 0));
        menu.add(new Snack("S05", "French Fries", 40, 45, "🍟", "Salted, with peri-peri dust", ALL, 1));
        menu.add(new Snack("S06", "Paneer Roll", 55, 35, "🌯", "Tandoori paneer wrapped in a rumali roti", on(MONDAY, TUESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY), 2));
        // Beverages
        menu.add(new Beverage("B01", "Masala Chai", 12, 150, "☕", "Ginger and cardamom chai", ALL, true));
        menu.add(new Beverage("B02", "Cold Coffee", 40, 60, "🧋", "Blended with ice cream", ALL, false));
        menu.add(new Beverage("B03", "Fresh Lime Soda", 25, 60, "🍋", "Sweet, salted or mixed", ALL, false));
        menu.add(new Beverage("B04", "Sweet Lassi", 35, 40, "🥛", "Thick dahi lassi", on(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY), false));
        // Desserts
        menu.add(new Dessert("D01", "Gulab Jamun (2 pcs)", 30, 50, "🍮", "Warm, in saffron syrup", ALL));
        menu.add(new Dessert("D02", "Ice Cream Cup", 30, 50, "🍨", "Vanilla, chocolate or butterscotch", ALL));
        menu.add(new Dessert("D03", "Choco Brownie", 45, 30, "🍫", "Fudgy brownie with chocolate sauce", on(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY)));
        return menu;
    }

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
        db.saveOrders(history);                         // one transaction for the whole history
        menu.persistStock();

        // about one collected order in four was rated; the star count leans towards 4 and 5
        List<Feedback> ratings = new ArrayList<>();
        for (Order o : history) {
            if (random.nextInt(4) != 0) continue;
            int stars = Math.min(5, 3 + random.nextInt(3) + (random.nextInt(3) == 0 ? 1 : 0));
            if (random.nextInt(12) == 0) stars = 2;
            ratings.add(new Feedback(o.getToken(), stars, COMMENTS[random.nextInt(COMMENTS.length)], o.getCollectedAt()));
        }
        ratings.forEach(db::saveFeedback);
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
