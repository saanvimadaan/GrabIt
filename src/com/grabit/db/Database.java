package com.grabit.db;

import com.grabit.model.Feedback;
import com.grabit.model.MenuItem;
import com.grabit.model.Order;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Persistence contract. The services only know this interface, so the storage can be swapped without
 * touching them:  {@link JdbcDatabase} (SQLite / MySQL through JDBC, the default) or {@link FileDatabase}
 * (plain text files, the fallback that needs no driver).
 *
 * Methods do not declare checked exceptions: implementations translate SQLException / IOException into the
 * unchecked {@link com.grabit.exception.DatabaseException}.
 */
public interface Database extends AutoCloseable {

    // ---- menu (Create / Read / Update / Delete) ----

    List<MenuItem> loadMenu();

    /** Insert or update. */
    void saveMenuItem(MenuItem item);

    /** @return true when a row was removed */
    boolean deleteMenuItem(String id);

    // ---- orders ----

    /** Insert a new order or update the status of an existing one (one atomic transaction). */
    void saveOrder(Order order);

    /** Many orders at once, all-or-nothing. */
    void saveOrders(Collection<Order> orders);

    List<Order> loadOrders();

    // ---- stock ----

    /** Remaining portions per menu item id for the given day. */
    void saveStock(LocalDate day, Map<String, Integer> stock);

    /** Returns an empty map if nothing was saved for that day (stock then starts fresh). */
    Map<String, Integer> loadStock(LocalDate day);

    // ---- feedback ----

    void saveFeedback(Feedback feedback);

    List<Feedback> loadFeedback();

    // ---- optional abilities (default = not supported) ----

    /** One line for the admin screen and the start-up banner. Never contains a password. */
    default String describe() {
        return getClass().getSimpleName();
    }

    /** Row counts per table, for the admin screen. */
    default Map<String, Long> tableCounts() {
        return Map.of();
    }

    /** Ready-made SQL reports (only a SQL database can answer these). */
    default Map<String, Object> sqlReport() {
        return Map.of("available", false,
                "message", "SQL reports need the JDBC database. Start GrabIt without --storage file.");
    }

    /** Writes a consistent copy of the whole database to {@code target}. */
    default void backupTo(Path target) throws IOException {
        throw new UnsupportedOperationException("Backup is available for the SQLite database only");
    }

    @Override
    default void close() { }
}
