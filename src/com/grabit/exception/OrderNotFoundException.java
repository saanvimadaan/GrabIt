package com.grabit.exception;

public class OrderNotFoundException extends GrabItException {

    private static final long serialVersionUID = 1L;

    public OrderNotFoundException(String token) {
        super("No order found for token " + token, 404);
    }
}
