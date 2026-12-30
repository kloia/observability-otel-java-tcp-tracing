package com.example.demo.components;

import static com.example.demo.components.Support.async;
import static com.example.demo.components.Support.io;
import static com.example.demo.components.Support.unknown;

import com.example.demo.ComponentCaller;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Siparis: olusturma ve iptal. */
final class OrderFlow {

    private static final int RESTOCK = 40;
    private static final Map<Integer, Integer> STOCK = new ConcurrentHashMap<>();

    private OrderFlow() {}

    static void register() {
        ComponentCaller.register("ORDER", OrderFlow::order);
        ComponentCaller.register("PRICING", OrderFlow::pricing);
        ComponentCaller.register("STOCK", OrderFlow::stock);
        ComponentCaller.register("PAYMENT", OrderFlow::payment);
        ComponentCaller.register("SHIPPING", OrderFlow::shipping);
    }

    private static String order(String op, String raw) throws Exception {
        switch (op) {
            case "create" -> {
                ComponentCaller.call("CUSTOMER", "get", raw);
                String price = ComponentCaller.call("PRICING", "calculate", raw);
                ComponentCaller.call("STOCK", "reserve", raw);
                ComponentCaller.call("PAYMENT", "charge", raw + ";" + price);
                String shipping = ComponentCaller.call("SHIPPING", "plan", raw);
                async("NOTIFY", "email", raw);
                return "SIPARIS_ALINDI," + price + "," + shipping;
            }
            case "cancel" -> {
                ComponentCaller.call("STOCK", "release", raw);
                ComponentCaller.call("PAYMENT", "refund", raw);
                return "SIPARIS_IPTAL";
            }
            default -> throw unknown("ORDER", op);
        }
    }

    private static String pricing(String op, String raw) throws Exception {
        if (!op.equals("calculate")) throw unknown("PRICING", op);
        io(2, 6);
        Payload p = Payload.parse(raw);
        int gross = p.number("adet", 1) * (50 + p.number("urun", 0) * 3);
        int discount = p.number("musteri", 0) % 10 == 0 ? gross / 10 : 0;
        return "tutar=" + (gross - discount) * 120 / 100;
    }

    private static String stock(String op, String raw) throws Exception {
        Payload p = Payload.parse(raw);
        int product = p.number("urun", 0);
        int quantity = p.number("adet", 1);
        switch (op) {
            case "reserve" -> {
                io(5, 20);
                int left = STOCK.merge(product, RESTOCK - quantity, (old, x) -> old - quantity);
                if (left < 0) {
                    STOCK.put(product, RESTOCK); // demo surekli calissin diye stok yenilenir
                    throw new IllegalStateException("Stok yok, urun=" + product);
                }
                return "kalan=" + left;
            }
            case "release" -> {
                io(5, 12);
                return "kalan=" + STOCK.merge(product, RESTOCK, (old, x) -> old + quantity);
            }
            case "summary" -> {
                io(30, 70);
                return "urunCesidi=" + STOCK.size();
            }
            default -> throw unknown("STOCK", op);
        }
    }

    private static String payment(String op, String raw) throws Exception {
        switch (op) {
            case "charge" -> {
                ComponentCaller.call("FRAUD", "score", raw);
                io(10, 30);
                ComponentCaller.call("LEDGER", "write", raw);
                return "ODEME_ALINDI";
            }
            case "refund" -> {
                io(10, 25);
                ComponentCaller.call("LEDGER", "write", raw);
                return "IADE_EDILDI";
            }
            default -> throw unknown("PAYMENT", op);
        }
    }

    private static String shipping(String op, String raw) throws Exception {
        if (!op.equals("plan")) throw unknown("SHIPPING", op);
        io(8, 25);
        return "teslimGun=" + (1 + Payload.parse(raw).number("musteri", 0) % 4);
    }
}
