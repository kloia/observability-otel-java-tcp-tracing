package com.example.demo.components;

import static com.example.demo.components.Support.io;
import static com.example.demo.components.Support.unknown;

import com.example.demo.ComponentCaller;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Kart provizyonu ve puan kazanimi. */
final class CardFlow {

    private static final Map<Integer, String> TOKENS = new ConcurrentHashMap<>();
    private static final Map<Integer, Integer> POINTS = new ConcurrentHashMap<>();

    private CardFlow() {}

    static void register() {
        ComponentCaller.register("CARD", CardFlow::card);
        ComponentCaller.register("CARD_VAULT", CardFlow::vault);
        ComponentCaller.register("POINTS", CardFlow::points);
    }

    private static String card(String op, String raw) throws Exception {
        if (!op.equals("authorize")) throw unknown("CARD", op);
        ComponentCaller.call("CARD_VAULT", "tokenize", raw);
        ComponentCaller.call("LIMIT", "check", raw);
        ComponentCaller.call("FRAUD", "score", raw);
        ComponentCaller.call("ACCOUNT", "debit", raw);
        ComponentCaller.call("LEDGER", "write", raw);
        return "PROVIZYON_ONAY," + ComponentCaller.call("POINTS", "earn", raw);
    }

    private static String vault(String op, String raw) throws Exception {
        if (!op.equals("tokenize")) throw unknown("CARD_VAULT", op);
        io(4, 12);
        return "token=" + TOKENS.computeIfAbsent(Payload.parse(raw).number("musteri", 0),
                k -> UUID.randomUUID().toString());
    }

    private static String points(String op, String raw) throws Exception {
        if (!op.equals("earn")) throw unknown("POINTS", op);
        io(3, 9);
        Payload p = Payload.parse(raw);
        return "puan=" + POINTS.merge(p.number("musteri", 0), p.number("tutar", 0) / 100, Integer::sum);
    }
}
