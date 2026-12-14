package com.grabit.model;

import java.util.LinkedHashMap;
import java.util.Map;

/** A student's star rating (1-5) and optional comment for a collected order. */
public record Feedback(String token, int rating, String comment, long createdAt) implements Reportable {

    @Override
    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("token", token);
        m.put("rating", rating);
        m.put("comment", comment);
        m.put("createdAt", createdAt);
        return m;
    }
}
