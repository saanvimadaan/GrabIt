package com.grabit.exception;

/**
 * UNCHECKED exception (extends RuntimeException) for bad input such as an invalid
 * name or quantity. Nobody is forced to catch it; the web layer turns it into HTTP 400.
 */
public class ValidationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ValidationException(String message) {
        super(message);
    }
}
