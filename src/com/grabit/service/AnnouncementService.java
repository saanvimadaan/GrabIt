package com.grabit.service;

import com.grabit.io.EventLog;
import com.grabit.model.Order;
import com.grabit.model.Reportable;
import com.grabit.util.BoundedBuffer;

import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

/**
 * PRODUCER - CONSUMER in a real feature.
 *
 *   producers : the cook threads and the web threads (through OrderService events) call publish()
 *   buffer    : BoundedBuffer&lt;Announcement&gt; (wait / notifyAll, see that class)
 *   consumer  : one daemon thread, "Announcer", takes messages out, keeps the latest few for the counter
 *               display ticker and appends every message to logs/grabit.log
 *
 * The producers never wait for the disk: if the buffer is full the message is dropped from the ticker
 * (offer() returns false) instead of stalling the kitchen.
 */
public class AnnouncementService {

    public record Announcement(long at, String type, String message) implements Reportable {
        @Override
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("at", at);
            m.put("type", type);
            m.put("message", message);
            return m;
        }
    }

    private static final int KEEP = 30;

    private final BoundedBuffer<Announcement> buffer = new BoundedBuffer<>(64);
    // LinkedList: addFirst / removeLast are O(1) and we never need recent.get(i), the case LinkedList is built for
    private final Deque<Announcement> recent = new LinkedList<>();     // guarded by "this"
    private final EventLog log;
    private final Thread consumer = new Thread(this::consumeLoop, "Announcer");
    private volatile int delivered;                                    // volatile: read by other threads without a lock

    public AnnouncementService(EventLog log) {
        this.log = log;
        consumer.setDaemon(true);
    }

    public void start() {
        consumer.start();
    }

    /** Interrupt wakes the consumer from wait(); join waits until it is really finished. */
    public void stop() {
        consumer.interrupt();
        try {
            consumer.join(1500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Producer side. Never blocks. */
    public boolean publish(String type, String message) {
        return buffer.offer(new Announcement(System.currentTimeMillis(), type, message));
    }

    /** Plugged into OrderService as a listener: {@code orders.addListener(announcements::onOrderEvent)}. */
    public void onOrderEvent(String event, Order order) {
        String who = order.getStudentName().split(" ")[0];
        switch (event) {
            case OrderListener.PLACED -> publish("info", order.getToken() + " placed by " + who);
            case OrderListener.STARTED -> publish("info", order.getToken() + " is being cooked");
            case OrderListener.READY -> publish("ready", order.getToken() + " · " + who + ", your order is ready at the counter!");
            case OrderListener.COLLECTED -> publish("info", order.getToken() + " collected, enjoy!");
            case OrderListener.CANCELLED -> publish("warn", order.getToken() + " was cancelled");
            default -> { /* ignore unknown events */ }
        }
    }

    private void consumeLoop() {
        try {
            while (!Thread.currentThread().isInterrupted()) {
                Announcement a = buffer.take();                       // WAITING while there is nothing to announce
                synchronized (this) {
                    recent.addFirst(a);
                    while (recent.size() > KEEP) {
                        recent.removeLast();
                    }
                }
                delivered++;
                log.append("[" + a.type() + "] " + a.message());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();                       // restore the flag and end the thread
        }
    }

    public synchronized List<Announcement> recent(int n) {
        return new ArrayList<>(recent.stream().limit(Math.max(1, n)).toList());
    }

    public int getDelivered() {
        return delivered;
    }

    public String threadState() {
        return consumer.getState().name();
    }
}
