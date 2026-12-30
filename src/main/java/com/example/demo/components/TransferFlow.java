package com.example.demo.components;

import static com.example.demo.components.Support.async;
import static com.example.demo.components.Support.io;
import static com.example.demo.components.Support.unknown;

import com.example.demo.ComponentCaller;

import java.util.Map;

/** Para transferi; doviz ise kur cevrimi de yapar. */
final class TransferFlow {

    private static final Map<String, Double> RATES = Map.of("TRY", 1.0, "USD", 40.0, "EUR", 45.0); // ornek kurlar

    private TransferFlow() {}

    static void register() {
        ComponentCaller.register("TRANSFER", TransferFlow::transfer);
        ComponentCaller.register("FX", TransferFlow::fx);
    }

    private static String transfer(String op, String raw) throws Exception {
        if (!op.equals("send")) throw unknown("TRANSFER", op);
        ComponentCaller.call("LIMIT", "check", raw);
        ComponentCaller.call("FRAUD", "score", raw);
        ComponentCaller.call("ACCOUNT", "debit", raw);
        String result = "";
        if (!Payload.parse(raw).text("doviz", "TRY").equals("TRY")) {
            result = "," + ComponentCaller.call("FX", "convert", raw);
        }
        ComponentCaller.call("ACCOUNT", "credit", raw);
        ComponentCaller.call("LEDGER", "write", raw);
        ComponentCaller.call("AUDIT", "log", raw);
        async("NOTIFY", "sms", raw);
        return "TRANSFER_TAMAM" + result;
    }

    private static String fx(String op, String raw) throws Exception {
        if (!op.equals("convert")) throw unknown("FX", op);
        io(15, 40);
        Payload p = Payload.parse(raw);
        long cents = Math.round(p.number("tutar", 0) / RATES.getOrDefault(p.text("doviz", "TRY"), 1.0) * 100);
        return "dovizTutar=" + cents / 100 + "." + String.format("%02d", cents % 100);
    }
}
