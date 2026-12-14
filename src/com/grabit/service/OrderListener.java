package com.grabit.service;

import com.grabit.model.Order;

/**
 * Observer pattern with a FUNCTIONAL INTERFACE: anything that wants to hear about order changes passes a
 * lambda (or a method reference) to OrderService.addListener(...).
 *
 *     orders.addListener((event, order) -> System.out.println(event + " " + order.getToken()));
 *
 * Events: PLACED, STARTED, READY, COLLECTED, CANCELLED.
 * The call happens while OrderService holds its lock, so a listener must be quick and must never block.
 */
@FunctionalInterface
public interface OrderListener {

    String PLACED = "PLACED";
    String STARTED = "STARTED";
    String READY = "READY";
    String COLLECTED = "COLLECTED";
    String CANCELLED = "CANCELLED";

    void onEvent(String event, Order order);
}
