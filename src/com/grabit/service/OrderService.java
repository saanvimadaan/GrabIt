package com.grabit.service;

import com.grabit.db.Database;
import com.grabit.exception.InvalidOrderException;
import com.grabit.exception.OrderNotFoundException;
import com.grabit.exception.OutOfStockException;
import com.grabit.exception.PaymentException;
import com.grabit.model.MenuItem;
import com.grabit.model.Order;
import com.grabit.model.OrderLine;
import com.grabit.model.OrderStatus;
import com.grabit.util.Page;
import com.grabit.util.TokenGenerator;
import com.grabit.util.Validator;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

/**
 * The heart of GrabIt: placing and cancelling orders, the waiting queue and the hand-over to the cooks.
 *
 * Every public method that touches shared state is synchronized on this object (the intrinsic lock),
 * so web threads and cook threads can never see a half-finished change (race conditions / critical section).
 * The cooks sleep inside wait() while there is nothing to do and are woken by notifyAll().
 */
public class OrderService {

    /** A line of a cart as sent by the browser. (A record is a compact immutable data class.) */
    public record LineRequest(String itemId, int qty) { }

    private static final int AVERAGE_PREP_MINUTES = 5;
    private static final int MAX_PER_ITEM = 10;

    private final MenuService menu;
    private final Database db;
    private final int cooks;
    private final int secondsPerMinute;
    private final long holdMillis;      // "change your mind" window before a cook may start an order

    private final PaymentService payments = new PaymentService();
    private final Map<String, Order> orders = new LinkedHashMap<>();   // token -> order, in placing order
    private final PriorityQueue<Order> waiting = new PriorityQueue<>(); // PLACED orders, oldest first
    private final List<OrderListener> listeners = new CopyOnWriteArrayList<>();   // safe to iterate while others add
    private boolean running = true;
    private boolean autoMode = true;

    public OrderService(MenuService menu, Database db, int cooks, int secondsPerMinute, long holdMillis) {
        this.menu = menu;
        this.db = db;
        this.cooks = Math.max(1, cooks);
        this.secondsPerMinute = Math.max(1, secondsPerMinute);
        this.holdMillis = Math.max(0, holdMillis);

        for (Order o : db.loadOrders()) {
            if (o.getStatus() == OrderStatus.PREPARING) {
                o.requeue();                 // the app stopped mid-cooking: cook it again
            }
            orders.put(o.getToken(), o);
            if (o.getStatus() == OrderStatus.PLACED) {
                waiting.add(o);
            }
            try {
                TokenGenerator.ensureAbove(TokenGenerator.numberOf(o.getToken()));
            } catch (NumberFormatException ignored) {
                // a token in an unexpected format does not matter for numbering
            }
        }
    }

    /** Observer registration. Pass a lambda or a method reference. */
    public void addListener(OrderListener listener) {
        listeners.add(listener);
    }

    private void fire(String event, Order order) {
        for (OrderListener l : listeners) {
            try {
                l.onEvent(event, order);
            } catch (RuntimeException e) {
                System.err.println("Order listener failed: " + e);     // one bad listener must not break an order
            }
        }
    }

    public int getCooks() { return cooks; }

    public int getSecondsPerMinute() { return secondsPerMinute; }

    public long getHoldMillis() { return holdMillis; }

    // ------------------------------------------------------------------ student actions

    /** Pay-at-counter order with no promo code (the original behaviour). */
    public Order place(String studentName, List<LineRequest> requests)
            throws InvalidOrderException, OutOfStockException {
        try {
            return place(studentName, requests, "COUNTER", Map.of(), "");
        } catch (PaymentException e) {
            throw new IllegalStateException(e);       // cannot happen: paying at the counter never fails
        }
    }

    /**
     * Places an order: reserves the portions, applies the promo code, takes the payment and queues the order.
     * It is all-or-nothing: if the promo is invalid or the payment is refused, every reserved portion is given back.
     */
    public synchronized Order place(String studentName, List<LineRequest> requests, String paymentMethod,
                                    Map<?, ?> paymentDetails, String promoCode)
            throws InvalidOrderException, OutOfStockException, PaymentException {
        if (requests == null || requests.isEmpty()) {
            throw new InvalidOrderException("Your tray is empty");
        }
        DayOfWeek today = LocalDate.now().getDayOfWeek();

        // merge duplicates: two lines for the same item become one
        Map<String, Integer> wanted = new LinkedHashMap<>();
        for (LineRequest r : requests) {
            wanted.merge(r.itemId(), r.qty(), Integer::sum);
        }

        Map<MenuItem, Integer> taken = new LinkedHashMap<>();
        List<OrderLine> lines = new ArrayList<>();
        try {
            for (Map.Entry<String, Integer> e : wanted.entrySet()) {
                MenuItem item = menu.find(e.getKey())
                        .orElseThrow(() -> new InvalidOrderException("Unknown menu item " + e.getKey()));
                int qty = e.getValue();
                if (!item.isAvailableOn(today)) {
                    throw new InvalidOrderException(item.getName() + " is not on today's menu");
                }
                if (qty > MAX_PER_ITEM) {
                    throw new InvalidOrderException("You can order at most " + MAX_PER_ITEM + " of " + item.getName());
                }
                if (!item.reserve(qty)) {
                    throw new OutOfStockException(item.getName(), item.getStock());
                }
                taken.put(item, qty);
                lines.add(new OrderLine(item.getId(), item.getName(), item.getCategory(),
                        item.getPrice(), qty, item.getPrepMinutes()));
            }
        } catch (InvalidOrderException | OutOfStockException ex) {
            // all-or-nothing: give back everything reserved so far, then let the error travel up (propagation)
            taken.forEach(MenuItem::restock);
            throw ex;
        }

        Order order;
        try {
            double subtotal = 0;
            for (OrderLine line : lines) {
                subtotal += line.getSubtotal();
            }
            double discount = Promotions.discountFor(promoCode, subtotal);
            PaymentService.Receipt receipt = payments.charge(paymentMethod, paymentDetails);
            order = new Order(TokenGenerator.next(), studentName, lines, receipt.method(), receipt.status(),
                    receipt.reference(), Promotions.normalise(promoCode), discount);
        } catch (InvalidOrderException | PaymentException ex) {
            taken.forEach(MenuItem::restock);          // bad promo or refused payment: put the portions back
            throw ex;
        }
        orders.put(order.getToken(), order);
        waiting.add(order);
        persist(order);
        fire(OrderListener.PLACED, order);
        notifyAll();                          // wake a sleeping cook
        return order;
    }

    public synchronized Order cancel(String token) throws OrderNotFoundException, InvalidOrderException {
        Order order = get(token);
        if (order.getStatus() != OrderStatus.PLACED) {
            throw new InvalidOrderException("Order " + order.getToken() + " is already "
                    + order.getStatus().getLabel().toLowerCase() + " and can no longer be cancelled");
        }
        waiting.remove(order);
        order.markCancelled();
        for (OrderLine line : order.getLines()) {
            menu.find(line.getItemId()).ifPresent(item -> item.restock(line.getQty()));
        }
        persist(order);
        fire(OrderListener.CANCELLED, order);
        return order;
    }

    public synchronized Order get(String token) throws OrderNotFoundException {
        String clean = Validator.requireToken(token);
        Order order = orders.get(clean);
        if (order == null) {
            throw new OrderNotFoundException(clean);
        }
        return order;
    }

    /** Estimated place in the line and waiting time for one order. */
    public synchronized Map<String, Object> queueInfo(String token) throws OrderNotFoundException {
        Order order = get(token);
        Map<String, Object> info = new LinkedHashMap<>();
        int position = 0;
        int eta = 0;

        if (order.getStatus() == OrderStatus.PLACED) {
            List<Order> line = new ArrayList<>(waiting);
            Collections.sort(line);           // PriorityQueue's iterator is not sorted, so sort a copy
            int aheadPrep = 0;
            ListIterator<Order> it = line.listIterator();
            while (it.hasNext()) {
                Order other = it.next();
                if (other.equals(order)) {
                    position = it.nextIndex();     // 1-based place in the line
                    break;
                }
                aheadPrep += other.getPrepMinutes();
            }
            // the cooks share the work in front of us, then someone cooks our order
            eta = (int) Math.ceil((aheadPrep + busyMinutes()) / cooks) + order.getPrepMinutes();
        } else if (order.getStatus() == OrderStatus.PREPARING) {
            eta = (int) Math.ceil(remainingMinutes(order));
        }

        info.put("status", order.getStatus());
        info.put("position", position);
        info.put("ahead", Math.max(0, position - 1));
        info.put("etaMinutes", eta);
        info.put("etaSeconds", eta * secondsPerMinute);
        info.put("waitingTotal", waiting.size());
        return info;
    }

    // ------------------------------------------------------------------ kitchen actions

    /**
     * Called by cook threads. The cook sleeps in wait() (WAITING) while there is nothing to do, and in
     * wait(timeout) (TIMED_WAITING) while the oldest order is still inside its cancel window.
     */
    public synchronized Order takeNext() throws InterruptedException {
        while (running) {
            if (autoMode && !waiting.isEmpty()) {
                long remaining = waiting.peek().getPlacedAt() + holdMillis - System.currentTimeMillis();
                if (remaining <= 0) {
                    break;                      // the oldest order is old enough: cook it
                }
                wait(remaining);
            } else {
                wait();
            }
        }
        if (!running) {
            return null;
        }
        Order order = waiting.poll();
        order.markStarted();
        persist(order);
        fire(OrderListener.STARTED, order);
        return order;
    }

    public synchronized void finish(Order order) {
        if (order.getStatus() == OrderStatus.PREPARING) {   // might already have been advanced by hand
            order.markReady();
            persist(order);
            fire(OrderListener.READY, order);
        }
    }

    /** A cook was interrupted half-way: put the order back at its old place in the line. */
    public synchronized void requeue(Order order) {
        if (order.getStatus() == OrderStatus.PREPARING) {
            order.requeue();
            waiting.add(order);
            persist(order);
            notifyAll();
        }
    }

    /** Manual control from the kitchen screen: PLACED -> PREPARING -> READY -> COLLECTED. */
    public synchronized Order advance(String token) throws OrderNotFoundException, InvalidOrderException {
        Order order = get(token);
        String event;
        switch (order.getStatus()) {
            case PLACED -> {
                waiting.remove(order);
                order.markStarted();
                event = OrderListener.STARTED;
            }
            case PREPARING -> {
                order.markReady();
                event = OrderListener.READY;
            }
            case READY -> {
                order.markCollected();
                event = OrderListener.COLLECTED;
            }
            default -> throw new InvalidOrderException("Order " + order.getToken() + " is "
                    + order.getStatus().getLabel().toLowerCase());
        }
        persist(order);
        fire(event, order);
        return order;
    }

    public synchronized Order collect(String token) throws OrderNotFoundException, InvalidOrderException {
        Order order = get(token);
        if (order.getStatus() != OrderStatus.READY) {
            throw new InvalidOrderException("Order " + order.getToken() + " is not ready yet");
        }
        order.markCollected();
        persist(order);
        fire(OrderListener.COLLECTED, order);
        return order;
    }

    public synchronized void setAutoMode(boolean value) {
        this.autoMode = value;
        notifyAll();
    }

    public synchronized boolean isAutoMode() { return autoMode; }

    public synchronized void shutdown() {
        running = false;
        notifyAll();
    }

    // ------------------------------------------------------------------ read-only views

    public synchronized List<Order> allOrders() {
        return new ArrayList<>(orders.values());
    }

    /**
     * A student's past orders, newest first, one page at a time.
     * filter -> sorted -> (Page.of does skip + limit): the classic stream pipeline.
     */
    public synchronized Page<Order> history(String studentName, int page, int size) {
        String wanted = Validator.requireName(studentName);
        List<Order> mine = orders.values().stream()
                .filter(o -> o.getStudentName().equalsIgnoreCase(wanted))
                .sorted(Comparator.comparingLong(Order::getPlacedAt).reversed())
                .toList();
        return Page.of(mine, page, size);
    }

    /** What the public counter display may show: tokens and first names only, no payment details. */
    public synchronized Map<String, Object> publicBoard() {
        Map<OrderStatus, List<Order>> byStatus = orders.values().stream()
                .collect(Collectors.groupingBy(Order::getStatus));
        List<Map<String, Object>> ready = byStatus.getOrDefault(OrderStatus.READY, List.of()).stream()
                .sorted(Comparator.comparingLong(Order::getReadyAt))
                .map(o -> tokenAndName(o, 0))
                .toList();
        List<Map<String, Object>> cooking = byStatus.getOrDefault(OrderStatus.PREPARING, List.of()).stream()
                .sorted()
                .map(o -> tokenAndName(o, Math.ceil(remainingMinutes(o))))
                .toList();
        List<Map<String, Object>> next = waiting.stream()
                .sorted()
                .limit(8)
                .map(o -> tokenAndName(o, 0))
                .toList();
        List<String> collected = byStatus.getOrDefault(OrderStatus.COLLECTED, List.of()).stream()
                .sorted(Comparator.comparingLong(Order::getCollectedAt).reversed())
                .limit(6)
                .map(Order::getToken)
                .toList();
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("ready", ready);
        b.put("preparing", cooking);
        b.put("next", next);
        b.put("inLine", waiting.size());
        b.put("recentlyCollected", collected);
        b.put("cooks", cooks);
        b.put("secondsPerMinute", secondsPerMinute);
        b.put("newOrderEtaMinutes", estimateNewOrderMinutes());
        return b;
    }

    private Map<String, Object> tokenAndName(Order o, double remaining) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("token", o.getToken());
        m.put("name", o.getStudentName().split(" ")[0]);
        m.put("remainingMinutes", remaining);
        return m;
    }

    private int estimateNewOrderMinutes() {
        int waitingPrep = waiting.stream().mapToInt(Order::getPrepMinutes).sum();
        return (int) Math.ceil((waitingPrep + busyMinutes()) / cooks) + AVERAGE_PREP_MINUTES;
    }

    /** Everything the kitchen screen needs, in one snapshot. */
    public synchronized Map<String, Object> board() {
        List<Order> queue = new ArrayList<>(waiting);
        Collections.sort(queue);
        // one pass over all orders, grouped by status
        Map<OrderStatus, List<Order>> byStatus = orders.values().stream()
                .collect(Collectors.groupingBy(Order::getStatus));
        List<Order> preparing = byStatus.getOrDefault(OrderStatus.PREPARING, List.of()).stream().sorted().toList();
        List<Order> ready = byStatus.getOrDefault(OrderStatus.READY, List.of()).stream().sorted().toList();
        List<Order> done = byStatus.getOrDefault(OrderStatus.COLLECTED, List.of()).stream()
                .sorted(Comparator.comparingLong(Order::getCollectedAt).reversed())
                .toList();

        List<Map<String, Object>> queueMaps = new ArrayList<>();
        int pos = 1;
        for (Order o : queue) {
            Map<String, Object> m = o.toMap();
            m.put("position", pos++);
            queueMaps.add(m);
        }
        List<Map<String, Object>> preparingMaps = new ArrayList<>();
        for (Order o : preparing) {
            Map<String, Object> m = o.toMap();
            m.put("remainingMinutes", Math.ceil(remainingMinutes(o)));
            preparingMaps.add(m);
        }

        Map<String, Object> b = new LinkedHashMap<>();
        b.put("queue", queueMaps);
        b.put("preparing", preparingMaps);
        b.put("ready", toMaps(ready));
        b.put("recentlyCollected", toMaps(done.subList(0, Math.min(5, done.size()))));
        b.put("autoMode", autoMode);
        b.put("cooks", cooks);
        b.put("secondsPerMinute", secondsPerMinute);
        b.put("holdSeconds", holdMillis / 1000);
        b.put("newOrderEtaMinutes", estimateNewOrderMinutes());
        return b;
    }

    // ------------------------------------------------------------------ helpers (caller holds the lock)

    private static List<Map<String, Object>> toMaps(List<Order> list) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Order o : list) {
            out.add(o.toMap());
        }
        return out;
    }

    private double remainingMinutes(Order o) {
        double elapsed = (System.currentTimeMillis() - o.getStartedAt()) / (secondsPerMinute * 1000.0);
        return Math.max(0, o.getPrepMinutes() - elapsed);
    }

    private double busyMinutes() {
        return orders.values().stream()
                .filter(o -> o.getStatus() == OrderStatus.PREPARING)
                .mapToDouble(this::remainingMinutes)
                .sum();
    }

    /** Saves just the order that changed (one small transaction) and today's remaining stock. */
    private void persist(Order changed) {
        menu.persistStock();
        db.saveOrder(changed);
    }
}
