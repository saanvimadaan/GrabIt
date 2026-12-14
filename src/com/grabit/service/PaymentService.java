package com.grabit.service;

import com.grabit.exception.PaymentException;

import java.security.SecureRandom;
import java.time.YearMonth;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * DEMO payment gateway. It checks the details the way a real checkout form would (UPI id format,
 * card number with the Luhn check, expiry, CVV) and then "approves" the payment. No money moves and
 * nothing sensitive is kept: the order stores only the method and a receipt reference.
 *
 * To see a declined payment in the demo, use a card number ending in 0002 or a UPI id ending in @fail.
 * A real shop would replace {@link #charge} with a call to Razorpay / Stripe / the bank's API.
 */
public class PaymentService {

    public static final List<String> METHODS = List.of("UPI", "CARD", "WALLET", "COUNTER");
    private static final List<String> WALLETS = List.of("PAYTM", "PHONEPE", "AMAZONPAY");

    private static final Pattern UPI = Pattern.compile("[a-zA-Z0-9._-]{2,}@[a-zA-Z]{2,}");
    private static final Pattern EXPIRY = Pattern.compile("(0[1-9]|1[0-2])\\s*/\\s*(\\d{2})");
    private static final String REF_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final SecureRandom random = new SecureRandom();

    /** What the order keeps after a payment. */
    public record Receipt(String method, String status, String reference) { }

    public Receipt charge(String rawMethod, Map<?, ?> details) throws PaymentException {
        String method = rawMethod == null ? "COUNTER" : rawMethod.trim().toUpperCase(Locale.ROOT);
        if (!METHODS.contains(method)) {
            throw new PaymentException("Choose a payment method");
        }
        switch (method) {
            case "COUNTER":
                return new Receipt("COUNTER", "PAY_AT_COUNTER", "");
            case "UPI":
                checkUpi(text(details, "upiId"));
                break;
            case "CARD":
                checkCard(details);
                break;
            default:
                if (!WALLETS.contains(text(details, "wallet").toUpperCase(Locale.ROOT))) {
                    throw new PaymentException("Pick a wallet to pay with");
                }
                break;
        }
        return new Receipt(method, "PAID", reference());
    }

    private void checkUpi(String id) throws PaymentException {
        if (!UPI.matcher(id).matches()) {
            throw new PaymentException("Enter a valid UPI id, for example riya@okbank");
        }
        if (id.toLowerCase(Locale.ROOT).endsWith("@fail")) {
            throw new PaymentException("Your bank declined the UPI request. Try another method");
        }
    }

    private void checkCard(Map<?, ?> d) throws PaymentException {
        String number = text(d, "cardNumber").replaceAll("[\\s-]", "");
        if (!number.matches("\\d{13,19}") || !luhnOk(number)) {
            throw new PaymentException("That card number does not look right. Check the digits");
        }
        var m = EXPIRY.matcher(text(d, "expiry"));
        if (!m.matches()) {
            throw new PaymentException("Enter the expiry as MM/YY");
        }
        YearMonth expiry = YearMonth.of(2000 + Integer.parseInt(m.group(2)), Integer.parseInt(m.group(1)));
        if (expiry.isBefore(YearMonth.now())) {
            throw new PaymentException("This card has expired");
        }
        if (!text(d, "cvv").matches("\\d{3,4}")) {
            throw new PaymentException("Enter the 3 or 4 digit security code (CVV)");
        }
        if (text(d, "cardName").length() < 2) {
            throw new PaymentException("Enter the name printed on the card");
        }
        if (number.endsWith("0002")) {
            throw new PaymentException("The card was declined by the bank. Try another card or method");
        }
    }

    /** Luhn checksum: double every second digit from the right, subtract 9 when it passes 9. */
    static boolean luhnOk(String digits) {
        int sum = 0;
        boolean doubleIt = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int n = digits.charAt(i) - '0';
            if (doubleIt) {
                n *= 2;
                if (n > 9) n -= 9;
            }
            sum += n;
            doubleIt = !doubleIt;
        }
        return sum % 10 == 0;
    }
    //this is the comment i added.
    private static String text(Map<?, ?> map, String key) {
        Object v = map == null ? null : map.get(key);
        return v instanceof String s ? s.trim() : "";
    }

    private String reference() {
        StringBuilder sb = new StringBuilder("PAY-");
        for (int i = 0; i < 8; i++) {
            sb.append(REF_ALPHABET.charAt(random.nextInt(REF_ALPHABET.length())));
        }
        return sb.toString();
    }
}
