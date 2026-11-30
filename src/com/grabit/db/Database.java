package com.grabit.db;

import com.grabit.model.Order;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Persistence contract. The services only know this interface, so the storage can be swapped
 * (the bundled FileDatabase today, a JDBC/MySQL class later - see schema.sql) without touching them.
 */
public interface Database {

    void saveOrders(Collection<Order> orders);

    List<Order> loadOrders();

    /** Remaining portions per menu item id for the given day. */
    void saveStock(LocalDate day, Map<String, Integer> stock);

    /** Returns an empty map if nothing was saved for that day (stock then starts fresh). */
    Map<String, Integer> loadStock(LocalDate day);
}
