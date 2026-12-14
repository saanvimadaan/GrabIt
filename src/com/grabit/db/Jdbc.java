package com.grabit.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Small JDBC toolbox. The nested interfaces are FUNCTIONAL INTERFACES (one abstract method each), so the
 * DAOs can pass lambdas for "how to bind the ? placeholders" and "how to turn one row into an object".
 *
 * Every statement is a PreparedStatement and every value goes through a ? placeholder. The SQL text is
 * therefore fixed at compile time and user input can never change its structure (no SQL injection).
 */
public final class Jdbc {

    private Jdbc() { }

    @FunctionalInterface
    public interface ConnectionSource {
        Connection open() throws SQLException;
    }

    /** Fills the ? placeholders (1-based). */
    @FunctionalInterface
    public interface Binder {
        void bind(PreparedStatement ps) throws SQLException;
    }

    /** ResultSet row -> Java object. GENERICS: R is whatever the caller wants back. */
    @FunctionalInterface
    public interface RowMapper<R> {
        R map(ResultSet rs) throws SQLException;
    }

    @FunctionalInterface
    public interface RowConsumer {
        void accept(ResultSet rs) throws SQLException;
    }

    /** A piece of work on an open connection. */
    @FunctionalInterface
    public interface SqlAction<R> {
        R run(Connection connection) throws SQLException;
    }

    public static final Binder NONE = ps -> { };

    /** executeQuery(): SELECT. Statement, ResultSet are closed by try-with-resources, even on error. */
    public static <R> List<R> query(Connection c, String sql, Binder binder, RowMapper<R> mapper) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            binder.bind(ps);
            try (ResultSet rs = ps.executeQuery()) {
                List<R> rows = new ArrayList<>();
                while (rs.next()) {                 // the cursor starts BEFORE the first row; next() moves it
                    rows.add(mapper.map(rs));
                }
                return rows;
            }
        }
    }

    public static void forEachRow(Connection c, String sql, Binder binder, RowConsumer consumer) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            binder.bind(ps);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    consumer.accept(rs);
                }
            }
        }
    }

    /** executeUpdate(): INSERT / UPDATE / DELETE. Returns how many rows were changed. */
    public static int update(Connection c, String sql, Binder binder) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            binder.bind(ps);
            return ps.executeUpdate();
        }
    }
}
