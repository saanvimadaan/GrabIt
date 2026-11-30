package com.grabit.exception;

/** Thrown for rule violations: empty cart, item not on today's menu, cancelling a started order... */
public class InvalidOrderException extends GrabItException {

    private static final long serialVersionUID = 1L;

    public InvalidOrderException(String message) {
        super(message, 400);
    }
}
