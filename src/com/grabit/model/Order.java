package com.grabit.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A student's pre-order. Natural ordering (Comparable) is "first come, first served",
 * which is exactly what the kitchen's PriorityQueue needs.
 */
public class Order implements Reportable, Comparable<Order> {

    private static final AtomicLong SEQUENCE = new AtomicLong();

    private final String token;
    private final String studentName;
    private final List<OrderLine> lines;
    private final long placedAt;
    private final long seq;

    // volatile: written by cook threads, read by web threads (visibility)
    private volatile OrderStatus status;
    private volatile long startedAt;
    private volatile long readyAt;
    private volatile long collectedAt;

    // payment details (a receipt only: card numbers are never stored)
    private final String paymentMethod;     // UPI, CARD, WALLET or COUNTER
    private final String paymentStatus;     // PAID or PAY_AT_COUNTER
    private final String paymentRef;        // e.g. PAY-7K2QX9 (empty for COUNTER)
    private final String promoCode;         // empty when none used
    private final double discount;

    /** New order placed right now, to be paid at the counter. */
    public Order(String token, String studentName, List<OrderLine> lines) {
        this(token, studentName, lines, OrderStatus.PLACED, System.currentTimeMillis(), 0, 0, 0);
    }

    /** New order placed right now with a payment method, receipt and optional promo discount. */
    public Order(String token, String studentName, List<OrderLine> lines,
                 String paymentMethod, String paymentStatus, String paymentRef, String promoCode, double discount) {
        this(token, studentName, lines, OrderStatus.PLACED, System.currentTimeMillis(), 0, 0, 0,
                paymentMethod, paymentStatus, paymentRef, promoCode, discount);
    }

    /** Older records and tests: no payment information, so the student pays at the counter. */
    public Order(String token, String studentName, List<OrderLine> lines, OrderStatus status,
                 long placedAt, long startedAt, long readyAt, long collectedAt) {
        this(token, studentName, lines, status, placedAt, startedAt, readyAt, collectedAt,
                "COUNTER", "PAY_AT_COUNTER", "", "", 0);
    }

    /** Full constructor, also used when orders are loaded back from the database. */
    public Order(String token, String studentName, List<OrderLine> lines, OrderStatus status,
                 long placedAt, long startedAt, long readyAt, long collectedAt,
                 String paymentMethod, String paymentStatus, String paymentRef, String promoCode, double discount) {
        this.paymentMethod = paymentMethod;
        this.paymentStatus = paymentStatus;
        this.paymentRef = paymentRef;
        this.promoCode = promoCode;
        this.discount = discount;
        this.token = token;
        this.studentName = studentName;
        this.lines = List.copyOf(lines);
        this.status = status;
        this.placedAt = placedAt;
        this.startedAt = startedAt;
        this.readyAt = readyAt;
        this.collectedAt = collectedAt;
        this.seq = SEQUENCE.incrementAndGet();
    }

    public String getToken() { return token; }
    public String getStudentName() { return studentName; }
    public List<OrderLine> getLines() { return lines; }
    public OrderStatus getStatus() { return status; }
    public long getPlacedAt() { return placedAt; }
    public long getStartedAt() { return startedAt; }
    public long getReadyAt() { return readyAt; }
    public long getCollectedAt() { return collectedAt; }
    public String getPaymentMethod() { return paymentMethod; }
    public String getPaymentStatus() { return paymentStatus; }
    public String getPaymentRef() { return paymentRef; }
    public String getPromoCode() { return promoCode; }
    public double getDiscount() { return discount; }

    /** Price of the dishes before any promo code. */
    public double getSubtotal() {
        double sum = 0;
        for (OrderLine line : lines) {
            sum += line.getSubtotal();
        }
        return sum;
    }

    /** What the student actually pays: dishes minus the promo discount. */
    public double getTotal() {
        return Math.max(0, getSubtotal() - discount);
    }

    public int getTotalQty() {
        int qty = 0;
        for (OrderLine line : lines) {
            qty += line.getQty();
        }
        return qty;
    }

    /** Longest single item plus half a minute for every extra portion. */
    public int getPrepMinutes() {
        int longest = 0;
        for (OrderLine line : lines) {
            longest = Math.max(longest, line.getPrepMinutes());
        }
        return Math.max(1, longest + (getTotalQty() - 1) / 2);
    }

    // ---- state transitions (kept inside the class so the rules live in one place) ----

    public void markStarted()   { status = OrderStatus.PREPARING; startedAt = System.currentTimeMillis(); }
    public void markReady()     { status = OrderStatus.READY;     readyAt = System.currentTimeMillis(); }
    public void markCollected() { status = OrderStatus.COLLECTED; collectedAt = System.currentTimeMillis(); }
    public void markCancelled() { status = OrderStatus.CANCELLED; }
    public void requeue()       { status = OrderStatus.PLACED;    startedAt = 0; }

    @Override
    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("token", token);
        m.put("student", studentName);
        m.put("status", status.name());
        m.put("statusLabel", status.getLabel());
        m.put("step", status.getStep());
        m.put("placedAt", placedAt);
        m.put("startedAt", startedAt);
        m.put("readyAt", readyAt);
        m.put("collectedAt", collectedAt);
        m.put("subtotal", getSubtotal());
        m.put("discount", discount);
        m.put("promoCode", promoCode);
        m.put("total", getTotal());
        m.put("paymentMethod", paymentMethod);
        m.put("paymentStatus", paymentStatus);
        m.put("paymentRef", paymentRef);
        m.put("totalQty", getTotalQty());
        m.put("prepMinutes", getPrepMinutes());
        List<Map<String, Object>> items = new ArrayList<>();
        for (OrderLine line : lines) {
            items.add(line.toMap());
        }
        m.put("items", items);
        return m;
    }

    @Override
    public int compareTo(Order other) {
        int byTime = Long.compare(placedAt, other.placedAt);
        return byTime != 0 ? byTime : Long.compare(seq, other.seq);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Order other && token.equals(other.token);
    }

    @Override
    public int hashCode() { return token.hashCode(); }

    @Override
    public String toString() {
        return token + " " + studentName + " " + status;
    }
}
