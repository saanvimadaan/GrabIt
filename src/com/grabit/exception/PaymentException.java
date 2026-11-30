package com.grabit.exception;

/** Thrown when a payment is refused or the payment details are not usable (HTTP 402). */
public class PaymentException extends GrabItException {

    private static final long serialVersionUID = 1L;

    public PaymentException(String message) {
        super(message, 402);
    }
}
