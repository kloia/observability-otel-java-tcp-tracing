package com.example.demo.components;

import java.util.HashMap;
import java.util.Map;

/** "musteri=12;tutar=500" bicimindeki TCP govdesini okur. */
final class Payload {
    private final Map<String, String> values = new HashMap<>();

    private Payload() {}

    static Payload parse(String raw) {
        Payload p = new Payload();
        for (String pair : raw.split(";")) {
            int i = pair.indexOf('=');
            if (i > 0) {
                p.values.put(pair.substring(0, i), pair.substring(i + 1));
            }
        }
        return p;
    }

    String text(String key, String defaultValue) {
        return values.getOrDefault(key, defaultValue);
    }

    int number(String key, int defaultValue) {
        String v = values.get(key);
        return v == null ? defaultValue : Integer.parseInt(v);
    }
}
