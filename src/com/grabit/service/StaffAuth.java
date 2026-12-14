package com.grabit.service;

import com.grabit.exception.GrabItException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Staff sign-in for the Kitchen, Sales and Admin screens. A staff member enters the PIN once and gets a
 * random session token (kept by the browser, sent as the X-Staff-Token header).
 *
 *  - The PIN is compared with MessageDigest.isEqual (constant time), so timing reveals nothing.
 *  - Five wrong tries lock sign-in for 30 seconds (brute-force guard).
 *  - Sessions live in a ConcurrentHashMap (thread-safe without our own locking) and expire after 8 hours.
 */
public class StaffAuth {

    private static final long SESSION_MILLIS = 8L * 3600 * 1000;
    private static final long LOCK_MILLIS = 30_000;
    private static final int MAX_TRIES = 5;

    private final byte[] pin;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Long> sessions = new ConcurrentHashMap<>();
    private int failures;
    private long lockedUntil;

    public StaffAuth(String pin) {
        this.pin = pin.getBytes(StandardCharsets.UTF_8);
    }

    public synchronized String login(String attempt) throws GrabItException {
        long now = System.currentTimeMillis();
        if (now < lockedUntil) {
            throw new GrabItException("Too many wrong PINs. Try again in " + ((lockedUntil - now) / 1000 + 1) + " seconds", 429);
        }
        byte[] given = (attempt == null ? "" : attempt.trim()).getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(pin, given)) {
            if (++failures >= MAX_TRIES) {
                failures = 0;
                lockedUntil = now + LOCK_MILLIS;
            }
            throw new GrabItException("Wrong PIN", 401);
        }
        failures = 0;
        byte[] raw = new byte[24];
        random.nextBytes(raw);
        String token = HexFormat.of().formatHex(raw);
        sessions.put(token, now + SESSION_MILLIS);
        return token;
    }

    public boolean isValid(String token) {
        if (token == null) {
            return false;
        }
        Long expires = sessions.get(token);
        if (expires == null) {
            return false;
        }
        if (expires < System.currentTimeMillis()) {
            sessions.remove(token);
            return false;
        }
        return true;
    }

    public void logout(String token) {
        if (token != null) {
            sessions.remove(token);
        }
    }

    /** Throws 401 unless the token belongs to a signed-in staff member. */
    public void require(String token) throws GrabItException {
        if (!isValid(token)) {
            throw new GrabItException("Staff sign-in required", 401);
        }
    }
}
