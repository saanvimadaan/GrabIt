package com.grabit.exception;

/**
 * UNCHECKED wrapper for java.sql.SQLException / IOException coming from the storage layer.
 * This is "exception translation": the services above the database layer do not need to
 * know whether the data lives in SQLite, MySQL or a text file, so they never see SQLException.
 * The original exception is kept as the cause so nothing is lost when debugging.
 */
public class DatabaseException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public DatabaseException(String message, Throwable cause) {
        super(message, cause);
    }

    public DatabaseException(String message) {
        super(message);
    }
}
