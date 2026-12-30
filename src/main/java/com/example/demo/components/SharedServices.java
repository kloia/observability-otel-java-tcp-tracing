package com.example.demo.components;

import static com.example.demo.components.Support.chance;
import static com.example.demo.components.Support.io;
import static com.example.demo.components.Support.unknown;

import com.example.demo.ComponentCaller;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Birden fazla is akisinin ortak kullandigi ic servisler. */
final class SharedServices {

    private static final int OPENING_BALANCE = 100_000;
    private static final Map<Integer, Integer> BALANCES = new ConcurrentHashMap<>();
    private static final AtomicLong LEDGER_COUNT = new AtomicLong();
    private static final AtomicLong LEDGER_TOTAL = new AtomicLong();
    private static final AtomicLong AUDIT_SEQ = new AtomicLong();

    private SharedServices() {}

    static void register() {
        ComponentCaller.register("CUSTOMER", SharedServices::customer);
        ComponentCaller.register("ACCOUNT", SharedServices::account);
        ComponentCaller.register("LIMIT", SharedServices::limit);
        ComponentCaller.register("FRAUD", SharedServices::fraud);
        ComponentCaller.register("LEDGER", SharedServices::ledger);
        ComponentCaller.register("AUDIT", SharedServices::audit);
        ComponentCaller.register("NOTIFY", SharedServices::notifyCustomer);
    }

    private static String customer(String op, String raw) throws Exception {
        if (!op.equals("get")) throw unknown("CUSTOMER", op);
        io(3, 10);
        int id = Payload.parse(raw).number("musteri", 0);
        return "segment=" + (id % 10 == 0 ? "VIP" : "STANDART");
    }

    private static String account(String op, String raw) throws Exception {
        Payload p = Payload.parse(raw);
        int amount = p.number("tutar", 0);
        switch (op) {
            case "debit" -> {
                io(5, 15);
                int left = BALANCES.merge(p.number("musteri", 0), OPENING_BALANCE - amount, (old, x) -> old - amount);
                if (left < 0) {
                    BALANCES.merge(p.number("musteri", 0), OPENING_BALANCE, (old, x) -> old + amount);
                    throw new IllegalStateException("Yetersiz bakiye");
                }
                return "bakiye=" + left;
            }
            case "credit" -> {
                io(5, 15);
                int now = BALANCES.merge(p.number("alici", 0), OPENING_BALANCE + amount, (old, x) -> old + amount);
                return "bakiye=" + now;
            }
            case "summary" -> {
                io(40, 90);
                return "toplamBakiye=" + BALANCES.values().stream().mapToLong(Integer::longValue).sum();
            }
            default -> throw unknown("ACCOUNT", op);
        }
    }

    private static String limit(String op, String raw) throws Exception {
        if (!op.equals("check")) throw unknown("LIMIT", op);
        io(2, 8);
        if (Payload.parse(raw).number("tutar", 0) > 4_900) {
            throw new IllegalStateException("Gunluk limit asildi");
        }
        return "limit=OK";
    }

    private static String fraud(String op, String raw) throws Exception {
        if (!op.equals("score")) throw unknown("FRAUD", op);
        io(20, 60);
        if (chance(3)) {
            throw new IllegalStateException("Supheli islem reddedildi");
        }
        return "skor=" + Math.floorMod(raw.hashCode(), 100);
    }

    private static String ledger(String op, String raw) throws Exception {
        switch (op) {
            case "write" -> {
                io(5, 15);
                LEDGER_TOTAL.addAndGet(Payload.parse(raw).number("tutar", 0));
                return "fis=" + LEDGER_COUNT.incrementAndGet();
            }
            case "summary" -> {
                io(60, 120);
                return "fisSayisi=" + LEDGER_COUNT.get() + ",toplam=" + LEDGER_TOTAL.get();
            }
            default -> throw unknown("LEDGER", op);
        }
    }

    private static String audit(String op, String raw) throws Exception {
        if (!op.equals("log")) throw unknown("AUDIT", op);
        io(1, 4);
        return "kayit=" + AUDIT_SEQ.incrementAndGet();
    }

    private static String notifyCustomer(String op, String raw) throws Exception {
        switch (op) {
            case "sms" -> io(30, 80);
            case "email" -> io(60, 150);
            default -> throw unknown("NOTIFY", op);
        }
        return op + "=GONDERILDI";
    }
}
