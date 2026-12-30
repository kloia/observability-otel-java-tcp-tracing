package com.example.demo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Butun component cagrilarinin gectigi TEK nokta. */
public final class ComponentCaller {

    private static final Map<String, Component> REGISTRY = new ConcurrentHashMap<>();

    private ComponentCaller() {}

    public static void register(String name, Component component) {
        REGISTRY.put(name, component);
    }

    public static String call(String component, String operation, String payload) throws Exception {
        // Eklenen tek satir: mevcut kod trace icine alindi.
        return CallTracing.trace(component, operation, () -> invoke(component, operation, payload));
    }

    /** call() metodunun onceki hali. */
    private static String invoke(String component, String operation, String payload) throws Exception {
        Component target = REGISTRY.get(component);
        if (target == null) {
            throw new IllegalArgumentException("Bilinmeyen component: " + component);
        }
        return target.execute(operation, payload);
    }
}
