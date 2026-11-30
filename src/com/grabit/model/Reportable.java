package com.grabit.model;

import java.util.Map;

/** Interface: an object that can describe itself as key/value data (turned into JSON for the web UI). */
public interface Reportable {
    Map<String, Object> toMap();
}
