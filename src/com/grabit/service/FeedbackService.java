package com.grabit.service;

import com.grabit.db.Database;
import com.grabit.exception.GrabItException;
import com.grabit.exception.InvalidOrderException;
import com.grabit.model.Feedback;
import com.grabit.model.Order;
import com.grabit.model.OrderStatus;
import com.grabit.util.Validator;

import java.util.Collection;
import java.util.IntSummaryStatistics;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** Star ratings. One rating per collected order. Aggregates are computed with stream collectors. */
public class FeedbackService {

    private final OrderService orders;
    private final Database db;
    private final Map<String, Feedback> byToken = new LinkedHashMap<>();

    public FeedbackService(OrderService orders, Database db) {
        this.orders = orders;
        this.db = db;
        for (Feedback f : db.loadFeedback()) {
            byToken.put(f.token(), f);
        }
    }

    public synchronized Feedback submit(String token, Object ratingRaw, Object commentRaw) throws GrabItException {
        Order order = orders.get(token);                          // OrderNotFoundException if unknown
        if (order.getStatus() != OrderStatus.COLLECTED) {
            throw new InvalidOrderException("You can rate an order after you have collected it");
        }
        if (byToken.containsKey(order.getToken())) {
            throw new InvalidOrderException("You have already rated " + order.getToken());
        }
        int rating = Validator.requireInt("Rating", ratingRaw, 1, 5);
        String comment = "";
        if (commentRaw instanceof String s && !s.isBlank()) {
            comment = Validator.requireText("Comment", s, 1, 140);
        }
        Feedback f = new Feedback(order.getToken(), rating, comment, System.currentTimeMillis());
        db.saveFeedback(f);
        byToken.put(f.token(), f);
        return f;
    }

    public synchronized Optional<Feedback> find(String token) {
        return Optional.ofNullable(byToken.get(token));
    }

    /** count / min / max / average in one pass: IntSummaryStatistics. */
    public synchronized IntSummaryStatistics overall() {
        return byToken.values().stream().mapToInt(Feedback::rating).summaryStatistics();
    }

    public synchronized List<Feedback> latest(int n) {
        return byToken.values().stream()
                .sorted((a, b) -> Long.compare(b.createdAt(), a.createdAt()))
                .limit(n)
                .toList();
    }

    /**
     * Average rating per menu item id. Every dish of a rated order gets that order's stars.
     * flatMap turns "orders -> lines" into one stream of (itemId, stars) pairs; groupingBy then collects
     * statistics per item.
     */
    public synchronized Map<String, IntSummaryStatistics> byDish(Collection<Order> allOrders) {
        return allOrders.stream()
                .filter(o -> byToken.containsKey(o.getToken()))
                .flatMap(o -> o.getLines().stream()
                        .map(line -> Map.entry(line.getItemId(), byToken.get(o.getToken()).rating())))
                .collect(Collectors.groupingBy(Map.Entry::getKey,
                        Collectors.summarizingInt(Map.Entry::getValue)));
    }
}
