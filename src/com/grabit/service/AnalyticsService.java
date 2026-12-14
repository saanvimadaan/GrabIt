package com.grabit.service;

import com.grabit.model.Order;
import com.grabit.model.OrderLine;
import com.grabit.model.OrderStatus;
import com.grabit.util.Lists;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.IntSummaryStatistics;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Sales analytics, written as STREAM PIPELINES:
 *
 *     source        .stream()
 *     intermediate  filter, map, flatMap, sorted, distinct, limit   (lazy: nothing runs yet)
 *     terminal      collect, sum, count, average, toList            (this starts the pipeline)
 *
 * The section x hour heat map is still a plain 2-D array (int[][]): a loop over rows and columns is the
 * natural tool for a grid.
 */
public class AnalyticsService {

    private static final int FIRST_HOUR = 8;     // 8 am
    private static final int HOUR_SLOTS = 13;    // 8 am .. 8 pm

    private final OrderService orders;
    private final FeedbackService feedback;
    private final ZoneId zone = ZoneId.systemDefault();

    public AnalyticsService(OrderService orders, FeedbackService feedback) {
        this.orders = orders;
        this.feedback = feedback;
    }

    public Map<String, Object> today() {
        LocalDate today = LocalDate.now();
        List<Order> all = orders.allOrders();

        // ---- the two working sets
        List<Order> todays = all.stream()
                .filter(o -> o.getStatus() != OrderStatus.CANCELLED)
                .filter(o -> dateOf(o).equals(today))
                .toList();
        long cancelled = all.stream()
                .filter(o -> o.getStatus() == OrderStatus.CANCELLED && dateOf(o).equals(today))
                .count();

        // ---- headline numbers
        double revenue = Lists.sumBy(todays, Order::getTotal);                     // generic helper + method reference
        int itemsSold = todays.stream().mapToInt(Order::getTotalQty).sum();
        OptionalDouble averageWaitMillis = todays.stream()
                .filter(o -> o.getReadyAt() > 0)
                .mapToLong(o -> o.getReadyAt() - o.getPlacedAt())
                .average();
        // TreeSet: no duplicates AND sorted, so the list of students served is alphabetical for free
        TreeSet<String> studentsServed = todays.stream().map(Order::getStudentName)
                .collect(Collectors.toCollection(TreeSet::new));
        long uniqueStudents = studentsServed.size();

        // ---- best sellers: group lines by dish, sum quantities, sort by quantity then name, keep six
        Map<String, Integer> qtyByDish = todays.stream()
                .flatMap(o -> o.getLines().stream())
                .collect(Collectors.groupingBy(OrderLine::getName, Collectors.summingInt(OrderLine::getQty)));
        List<Map<String, Object>> top = qtyByDish.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(6)
                .map(e -> row("name", e.getKey(), "qty", e.getValue()))
                .toList();

        // ---- revenue by section (start with every section at 0 so empty ones still show)
        Map<String, Double> revenueByCategory = new LinkedHashMap<>();
        for (String category : MenuService.CATEGORIES) {
            revenueByCategory.put(category, 0.0);
        }
        todays.stream()
                .flatMap(o -> o.getLines().stream())
                .collect(Collectors.groupingBy(OrderLine::getCategory, Collectors.summingDouble(OrderLine::getSubtotal)))
                .forEach((category, sum) -> revenueByCategory.merge(category, sum, Double::sum));

        // ---- payment mix
        Map<String, Long> paymentMix = new LinkedHashMap<>();
        for (String method : PaymentService.METHODS) {
            paymentMix.put(method, 0L);
        }
        todays.stream()
                .collect(Collectors.groupingBy(Order::getPaymentMethod, Collectors.counting()))
                .forEach(paymentMix::put);

        // ---- heat map: 2-D array, one row per section, one column per hour
        int[][] heat = new int[MenuService.CATEGORIES.length][HOUR_SLOTS];
        for (Order o : todays) {
            int hourSlot = Math.max(0, Math.min(HOUR_SLOTS - 1, hourOf(o) - FIRST_HOUR));
            for (OrderLine line : o.getLines()) {
                int row = categoryIndex(line.getCategory());
                if (row >= 0) {
                    heat[row][hourSlot] += line.getQty();
                }
            }
        }
        int busiestSlot = -1;
        int busiestTotal = 0;
        for (int h = 0; h < HOUR_SLOTS; h++) {
            int sum = 0;
            for (int[] row : heat) {
                sum += row[h];
            }
            if (sum > busiestTotal) {
                busiestTotal = sum;
                busiestSlot = h;
            }
        }

        // ---- 7-day trend: TreeMap keeps the dates sorted
        Map<LocalDate, Double> revenueByDay = all.stream()
                .filter(o -> o.getStatus() != OrderStatus.CANCELLED)
                .collect(Collectors.groupingBy(this::dateOf, TreeMap::new, Collectors.summingDouble(Order::getTotal)));
        Map<LocalDate, Long> ordersByDay = all.stream()
                .filter(o -> o.getStatus() != OrderStatus.CANCELLED)
                .collect(Collectors.groupingBy(this::dateOf, TreeMap::new, Collectors.counting()));
        List<Map<String, Object>> trend = new ArrayList<>();
        for (int i = 6; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            trend.add(row("date", d.toString(),
                    "label", d.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH),
                    "revenue", revenueByDay.getOrDefault(d, 0.0),
                    "orders", ordersByDay.getOrDefault(d, 0L).intValue(),
                    "today", d.equals(today)));
        }

        // ---- regulars: students with the most orders in the last 7 days
        LocalDate weekStart = today.minusDays(6);
        List<Map<String, Object>> regulars = all.stream()
                .filter(o -> o.getStatus() != OrderStatus.CANCELLED && !dateOf(o).isBefore(weekStart))
                .collect(Collectors.groupingBy(Order::getStudentName, Collectors.counting()))
                .entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(5)
                .map(e -> row("name", e.getKey(), "orders", e.getValue()))
                .toList();

        // ---- ratings
        IntSummaryStatistics stars = feedback.overall();
        Map<String, String> nameById = all.stream()
                .flatMap(o -> o.getLines().stream())
                .collect(Collectors.toMap(OrderLine::getItemId, OrderLine::getName, (first, second) -> second));
        List<Map<String, Object>> topRated = feedback.byDish(all).entrySet().stream()
                .filter(e -> e.getValue().getCount() >= 2)
                .sorted((a, b) -> {
                    int byAverage = Double.compare(b.getValue().getAverage(), a.getValue().getAverage());
                    return byAverage != 0 ? byAverage : Long.compare(b.getValue().getCount(), a.getValue().getCount());
                })
                .limit(4)
                .map(e -> row("name", nameById.getOrDefault(e.getKey(), e.getKey()),
                        "average", Math.round(e.getValue().getAverage() * 10) / 10.0,
                        "votes", e.getValue().getCount()))
                .toList();

        List<String> hourLabels = new ArrayList<>();
        for (int h = 0; h < HOUR_SLOTS; h++) {
            hourLabels.add(hourLabel(FIRST_HOUR + h));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("date", today.toString());
        out.put("revenue", revenue);
        out.put("orders", todays.size());
        out.put("cancelled", cancelled);
        out.put("itemsSold", itemsSold);
        out.put("uniqueStudents", uniqueStudents);
        out.put("studentNames", studentsServed.stream().limit(60).toList());
        out.put("averageOrder", todays.isEmpty() ? 0.0 : revenue / todays.size());
        out.put("averageWaitMinutes", averageWaitMillis.isPresent() ? averageWaitMillis.getAsDouble() / 60000.0 : 0.0);
        out.put("topItems", top);
        out.put("revenueByCategory", revenueByCategory);
        out.put("paymentMix", paymentMix);
        out.put("trend", trend);
        out.put("regulars", regulars);
        out.put("categories", MenuService.CATEGORIES);
        out.put("hours", hourLabels);
        out.put("heatmap", heat);
        out.put("busiestHour", busiestSlot < 0 ? null : hourLabel(FIRST_HOUR + busiestSlot));
        out.put("ratingAverage", stars.getCount() == 0 ? 0.0 : Math.round(stars.getAverage() * 10) / 10.0);
        out.put("ratingCount", stars.getCount());
        out.put("topRated", topRated);
        return out;
    }

    /** The dishes that sold best over the last 7 days (ids), for the "Trending" badge on the menu. */
    public Set<String> trendingIds(int n) {
        long weekAgo = System.currentTimeMillis() - 7L * 24 * 3600 * 1000;
        return orders.allOrders().stream()
                .filter(o -> o.getStatus() != OrderStatus.CANCELLED && o.getPlacedAt() >= weekAgo)
                .flatMap(o -> o.getLines().stream())
                .collect(Collectors.groupingBy(OrderLine::getItemId, Collectors.summingInt(OrderLine::getQty)))
                .entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(n)
                .map(Map.Entry::getKey)
                .collect(Collectors.toCollection(LinkedHashSet::new));   // unique AND ranked: LinkedHashSet keeps the order
    }

    // ------------------------------------------------------------------ helpers

    /** Small ordered map from alternating key, value arguments (varargs). */
    private static Map<String, Object> row(Object... keyValues) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            m.put((String) keyValues[i], keyValues[i + 1]);
        }
        return m;
    }

    private LocalDate dateOf(Order o) {
        return Instant.ofEpochMilli(o.getPlacedAt()).atZone(zone).toLocalDate();
    }

    private int hourOf(Order o) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(o.getPlacedAt()), zone).getHour();
    }

    private static int categoryIndex(String category) {
        for (int i = 0; i < MenuService.CATEGORIES.length; i++) {
            if (MenuService.CATEGORIES[i].equals(category)) {
                return i;
            }
        }
        return -1;
    }

    private static String hourLabel(int hour24) {
        int h = hour24 % 12 == 0 ? 12 : hour24 % 12;
        return h + (hour24 < 12 ? "am" : "pm");
    }

    /** Kept for completeness: a reusable "group and count" built from a classifier function. */
    static <T, K> Map<K, Long> countBy(List<T> list, Function<? super T, ? extends K> classifier) {
        return list.stream().collect(Collectors.groupingBy(classifier, LinkedHashMap::new, Collectors.counting()));
    }
}
