package com.grabit.db;

import com.grabit.exception.DatabaseException;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * JDBC: abstract base class of every DAO. It owns the two patterns that must never be copied
 * and pasted wrongly:
 *
 *   inConnection  - open, run, always close (try-with-resources), translate SQLException.
 *   inTransaction - setAutoCommit(false), run, commit; on ANY failure rollback(), then rethrow.
 *
 * A TRANSACTION groups several statements so they succeed or fail together (atomicity). Saving an order
 * writes one customer_order row and several order_line rows: either all of them are stored or none.
 */
public abstract class JdbcSupport {

    private final Jdbc.ConnectionSource source;

    protected JdbcSupport(Jdbc.ConnectionSource source) {
        this.source = source;
    }

    protected <R> R inConnection(Jdbc.SqlAction<R> work) {
        try (Connection c = source.open()) {
            return work.run(c);
        } catch (SQLException e) {
            throw new DatabaseException("Database error: " + e.getMessage(), e);
        }
    }

    protected <R> R inTransaction(Jdbc.SqlAction<R> work) {
        try (Connection c = source.open()) {
            boolean previous = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                R result = work.run(c);
                c.commit();
                return result;
            } catch (SQLException | RuntimeException e) {     // multi-catch, then "precise rethrow"
                c.rollback();                                  // undo every statement of this transaction
                throw e;
            } finally {
                c.setAutoCommit(previous);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Database error: " + e.getMessage(), e);
        }
    }
}
