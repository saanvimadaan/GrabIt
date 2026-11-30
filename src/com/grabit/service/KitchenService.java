package com.grabit.service;

import com.grabit.model.Order;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The kitchen: a few cook threads that repeatedly take the next order from OrderService,
 * "cook" it (Thread.sleep) and mark it ready.
 *
 * Shows: Runnable, Thread, start(), sleep(), join(), interrupt(), daemon threads, priorities
 * and the thread life-cycle (NEW, RUNNABLE, WAITING, TIMED_WAITING, TERMINATED).
 */
public class KitchenService {

    private final OrderService orders;
    private final List<Cook> cooks = new ArrayList<>();

    public KitchenService(OrderService orders) {
        this.orders = orders;
    }

    public void start(int count) {
        for (int i = 1; i <= count; i++) {
            Cook cook = new Cook(orders, "Cook-" + i);
            cook.thread.setDaemon(true);                       // never keeps the JVM alive on its own
            cook.thread.setPriority(Thread.NORM_PRIORITY);
            cooks.add(cook);
            cook.thread.start();                               // NEW -> RUNNABLE
        }
    }

    /** Stops all cooks: interrupt() wakes them from sleep/wait, join() waits until they are TERMINATED. */
    public void stop() {
        orders.shutdown();
        for (Cook cook : cooks) {
            cook.thread.interrupt();
        }
        for (Cook cook : cooks) {
            try {
                cook.thread.join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /** Live thread states for the kitchen screen. */
    public List<Map<String, Object>> cookStates() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Cook cook : cooks) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", cook.thread.getName());
            m.put("state", cook.thread.getState().name());
            m.put("working", cook.currentToken);
            list.add(m);
        }
        return list;
    }

    /** One cook = one Runnable running in its own Thread. */
    private static final class Cook implements Runnable {
        private final OrderService orders;
        private final Thread thread;
        private volatile String currentToken;

        Cook(OrderService orders, String name) {
            this.orders = orders;
            this.thread = new Thread(this, name);              // state: NEW until start() is called
        }

        @Override
        public void run() {
            while (!Thread.currentThread().isInterrupted()) {
                Order current = null;
                try {
                    current = orders.takeNext();               // WAITING while the queue is empty
                    if (current == null) {
                        break;                                 // kitchen is closing
                    }
                    currentToken = current.getToken();
                    long cookingMillis = current.getPrepMinutes() * orders.getSecondsPerMinute() * 1000L;
                    Thread.sleep(cookingMillis);               // TIMED_WAITING while "cooking"
                    orders.finish(current);
                } catch (InterruptedException e) {
                    if (current != null) {
                        orders.requeue(current);               // do not lose the order
                    }
                    Thread.currentThread().interrupt();        // restore the flag so the loop ends
                } finally {
                    currentToken = null;
                }
            }
        }
    }
}
