package com.grabit.service;

import com.grabit.model.Order;
import com.grabit.model.OrderLine;
import com.grabit.model.OrderStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Daily sales analytics: totals, best sellers, revenue by section, a 7-day trend
 * and a 2-D array (section x hour) that feeds the heat-map on the dashboard.
 */
public class AnalyticsService {

    private static final int FIRST_HOUR = 8;     // 8 am
    private static final int HOUR_SLOTS = 13;    // 8 am .. 8 pm

    private final OrderService orders;
    private final ZoneId zone = ZoneId.systemDefault();

    public AnalyticsService(OrderService orders) {
        this.orders = orders;
    }

    public Map<String, Object> today() {
        LocalDate today = LocalDate.now();
        List<Order> all = orders.allOrders();

        double revenue = 0;
        int orderCount = 0;
        int cancelled = 0;
        int itemsSold = 0;
        long waitMillis = 0;
        int waitSamples = 0;

        Map<String, Integer> qtyByItem = new HashMap<>();
        Map<String, Double> revenueByCategory = new LinkedHashMap<>();
        for (String category : MenuService.CATEGORIES) {
            revenueByCategory.put(category, 0.0);
        }
        int[][] heat = new int[MenuService.CATEGORIES.length][HOUR_SLOTS];   // multi-dimensional array

        // last 7 days: date -> {revenue, orders}; TreeMap keeps the dates sorted
        Map<LocalDate, double[]> week = new TreeMap<>();
        for (int i = 6; i >= 0; i--) {
            week.put(today.minusDays(i), new double[2]);
        }

        for (Order o : all) {
            if (o.getStatus() == OrderStatus.CANCELLED && !dateOf(o).equals(today)) {
                continue;
            }
            LocalDateTime placed = LocalDateTime.ofInstant(Instant.ofEpochMilli(o.getPlacedAt()), zone);
            LocalDate date = placed.toLocalDate();

            if (o.getStatus() == OrderStatus.CANCELLED) {
                cancelled++;
                continue;
            }
            double[] day = week.get(date);
            if (day != null) {
                day[0] += o.getTotal();
                day[1] += 1;
            }
            if (!date.equals(today)) {
                continue;
            }

            orderCount++;
            revenue += o.getTotal();
            if (o.getReadyAt() > 0) {
                waitMillis += o.getReadyAt() - o.getPlacedAt();
                waitSamples++;
            }
            int hourSlot = Math.max(0, Math.min(HOUR_SLOTS - 1, placed.getHour() - FIRST_HOUR));
            for (OrderLine line : o.getLines()) {
                itemsSold += line.getQty();
                qtyByItem.merge(line.getName(), line.getQty(), Integer::sum);
                revenueByCategory.merge(line.getCategory(), line.getSubtotal(), Double::sum);
                int row = categoryIndex(line.getCategory());
                if (row >= 0) {
                    heat[row][hourSlot] += line.getQty();
                }
            }
        }

        // best sellers: sort entries by quantity (descending), then by name
        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(qtyByItem.entrySet());
        sorted.sort((a, b) -> {
            int byQty = Integer.compare(b.getValue(), a.getValue());
            return byQty != 0 ? byQty : a.getKey().compareTo(b.getKey());
        });
        List<Map<String, Object>> top = new ArrayList<>();
        for (int i = 0; i < Math.min(6, sorted.size()); i++) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", sorted.get(i).getKey());
            m.put("qty", sorted.get(i).getValue());
            top.add(m);
        }

        // busiest hour = column of the heat-map with the largest total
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

        List<Map<String, Object>> trend = new ArrayList<>();
        for (Map.Entry<LocalDate, double[]> e : week.entrySet()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", e.getKey().toString());
            m.put("label", e.getKey().getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH));
            m.put("revenue", e.getValue()[0]);
            m.put("orders", (int) e.getValue()[1]);
            m.put("today", e.getKey().equals(today));
            trend.add(m);
        }

        List<String> hourLabels = new ArrayList<>();
        for (int h = 0; h < HOUR_SLOTS; h++) {
            hourLabels.add(hourLabel(FIRST_HOUR + h));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("date", today.toString());
        out.put("revenue", revenue);
        out.put("orders", orderCount);
        out.put("cancelled", cancelled);
        out.put("itemsSold", itemsSold);
        out.put("averageOrder", orderCount == 0 ? 0.0 : revenue / orderCount);
        out.put("averageWaitMinutes", waitSamples == 0 ? 0.0 : waitMillis / 60000.0 / waitSamples);
        out.put("topItems", top);
        out.put("revenueByCategory", revenueByCategory);
        out.put("trend", trend);
        out.put("categories", MenuService.CATEGORIES);
        out.put("hours", hourLabels);
        out.put("heatmap", heat);
        out.put("busiestHour", busiestSlot < 0 ? null : hourLabel(FIRST_HOUR + busiestSlot));
        return out;
    }

    private LocalDate dateOf(Order o) {
        return Instant.ofEpochMilli(o.getPlacedAt()).atZone(zone).toLocalDate();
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
}
