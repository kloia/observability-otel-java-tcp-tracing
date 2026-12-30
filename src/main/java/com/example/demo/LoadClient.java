package com.example.demo;

import com.example.demo.components.AllComponents;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;

/** TCP uzerinden surekli istek gonderir. */
final class LoadClient {

    private static final AtomicLong OK = new AtomicLong();
    private static final AtomicLong ERR = new AtomicLong();

    private LoadClient() {}

    static void run(String host, int port, int connections, int seconds) throws InterruptedException {
        long end = seconds <= 0 ? Long.MAX_VALUE : System.currentTimeMillis() + seconds * 1000L;
        Thread[] threads = new Thread[connections];
        for (int i = 0; i < connections; i++) {
            threads[i] = new Thread(() -> loop(host, port, end), "client-" + i);
            threads[i].start();
        }
        Thread reporter = new Thread(() -> {
            try {
                while (true) {
                    Thread.sleep(5000);
                    System.out.println("istek ok=" + OK.get() + " hata=" + ERR.get());
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }, "reporter");
        reporter.setDaemon(true);
        reporter.start();
        for (Thread t : threads) {
            t.join();
        }
        System.out.println("BITTI ok=" + OK.get() + " hata=" + ERR.get());
    }

    private static void loop(String host, int port, long end) {
        try (Socket socket = new Socket(host, port);
             var out = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8);
             var in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
            while (System.currentTimeMillis() < end) {
                out.println(nextRequest());
                String response = in.readLine();
                if (response == null) {
                    return;
                }
                (response.startsWith("OK") ? OK : ERR).incrementAndGet();
                Thread.sleep(100);
            }
        } catch (Exception e) {
            System.err.println("client hatasi: " + e);
        }
    }

    /** Her TCP istegi farkli bir is akisina gider. */
    private static String nextRequest() {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        int customer = 1 + rnd.nextInt(500);
        int amount = 50 + rnd.nextInt(5_000);
        int dice = rnd.nextInt(100);
        if (dice < 20) {
            return "ORDER|create|" + orderBody(rnd, customer);
        } else if (dice < 25) {
            return "ORDER|cancel|" + orderBody(rnd, customer);
        } else if (dice < 45) {
            String currency = new String[] {"TRY", "USD", "EUR"}[rnd.nextInt(3)];
            return "TRANSFER|send|musteri=" + customer + ";alici=" + (1 + rnd.nextInt(500))
                    + ";tutar=" + amount + ";doviz=" + currency;
        } else if (dice < 60) {
            return "LOAN|apply|musteri=" + customer + ";tutar=" + amount * 20 + ";vade=" + 12 * (1 + rnd.nextInt(3));
        } else if (dice < 80) {
            return "CARD|authorize|musteri=" + customer + ";tutar=" + amount;
        } else if (dice < 85) {
            return "REPORT|daily|gun=bugun";
        }
        return String.format("CMP_%03d|run|musteri=%d", 1 + rnd.nextInt(AllComponents.GENERATED), customer);
    }

    private static String orderBody(ThreadLocalRandom rnd, int customer) {
        return "musteri=" + customer + ";urun=" + (1 + rnd.nextInt(20)) + ";adet=" + (1 + rnd.nextInt(3));
    }
}
