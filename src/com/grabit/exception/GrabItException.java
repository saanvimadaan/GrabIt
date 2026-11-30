package com.grabit.exception;

/**
 * Base class of all business errors. It is a CHECKED exception, so callers
 * are forced to handle (catch) or declare (throws) it. Each one carries the
 * HTTP status the web layer should answer with.
 */
public class GrabItException extends Exception {

    private static final long serialVersionUID = 1L;

    private final int statusCode;

    public GrabItException(String message, int statusCode) {
        super(message);
        this.statusCode = statusCode;
    }

    public int getStatusCode() { return statusCode; }
}
