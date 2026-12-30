package com.example.demo.components;

import com.example.demo.CallTracing;
import com.example.demo.ComponentCaller;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;

final class Support {
    static final ExecutorService POOL = CallTracing.wrap(Executors.newFixedThreadPool(8, r -> {
        Thread t = new Thread(r, "app-async");
        t.setDaemon(true);
        return t;
    }));

    private Support() {}

    /** Veritabani, disk veya dis sistem beklemesini taklit eder. */
    static void io(int minMs, int maxMs) throws InterruptedException {
        Thread.sleep(ThreadLocalRandom.current().nextInt(minMs, maxMs + 1));
    }

    static boolean chance(int percent) {
        return ThreadLocalRandom.current().nextInt(100) < percent;
    }

    /** Cevabi beklenmeyen cagri; baska thread'de calisir. */
    static void async(String component, String operation, String payload) {
        POOL.submit(() -> ComponentCaller.call(component, operation, payload));
    }

    static IllegalArgumentException unknown(String component, String operation) {
        return new IllegalArgumentException(component + " bilinmeyen operasyon: " + operation);
    }
}
