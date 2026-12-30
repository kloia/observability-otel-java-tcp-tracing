package com.example.demo.components;

import static com.example.demo.components.Support.io;
import static com.example.demo.components.Support.unknown;

import com.example.demo.ComponentCaller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Kredi basvurusu: skor, risk, odeme plani, sozlesme. */
final class LoanFlow {

    private LoanFlow() {}

    static void register() {
        ComponentCaller.register("LOAN", LoanFlow::loan);
        ComponentCaller.register("CREDIT_SCORE", LoanFlow::creditScore);
        ComponentCaller.register("BUREAU", LoanFlow::bureau);
        ComponentCaller.register("RISK", LoanFlow::risk);
        ComponentCaller.register("LOAN_PLAN", LoanFlow::plan);
        ComponentCaller.register("DOCUMENT", LoanFlow::document);
    }

    private static String loan(String op, String raw) throws Exception {
        if (!op.equals("apply")) throw unknown("LOAN", op);
        ComponentCaller.call("CUSTOMER", "get", raw);
        String score = ComponentCaller.call("CREDIT_SCORE", "calculate", raw);
        String decision = ComponentCaller.call("RISK", "evaluate", raw + ";" + score);
        if (decision.equals("RED")) {
            ComponentCaller.call("AUDIT", "log", raw);
            return "KREDI_RED"; // is kurali sonucu, teknik hata degil
        }
        String plan = ComponentCaller.call("LOAN_PLAN", "build", raw);
        String document = ComponentCaller.call("DOCUMENT", "generate", raw + ";" + plan);
        ComponentCaller.call("AUDIT", "log", raw);
        return "KREDI_ONAY," + plan + "," + document;
    }

    private static String creditScore(String op, String raw) throws Exception {
        if (!op.equals("calculate")) throw unknown("CREDIT_SCORE", op);
        int delays = Payload.parse(ComponentCaller.call("BUREAU", "query", raw)).number("gecikme", 0);
        io(5, 15);
        return "skor=" + (1_700 - delays * 250);
    }

    /** Yavas dis sistem ornegi. */
    private static String bureau(String op, String raw) throws Exception {
        if (!op.equals("query")) throw unknown("BUREAU", op);
        io(120, 300);
        return "gecikme=" + Payload.parse(raw).number("musteri", 0) % 5;
    }

    private static String risk(String op, String raw) throws Exception {
        if (!op.equals("evaluate")) throw unknown("RISK", op);
        io(10, 25);
        return Payload.parse(raw).number("skor", 0) >= 1_000 ? "ONAY" : "RED";
    }

    private static String plan(String op, String raw) throws Exception {
        if (!op.equals("build")) throw unknown("LOAN_PLAN", op);
        io(3, 8);
        Payload p = Payload.parse(raw);
        int months = p.number("vade", 12);
        double rate = 0.03;
        double installment = p.number("tutar", 0) * rate / (1 - Math.pow(1 + rate, -months));
        return "taksit=" + Math.round(installment);
    }

    private static String document(String op, String raw) throws Exception {
        if (!op.equals("generate")) throw unknown("DOCUMENT", op);
        io(40, 100);
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
        return "sozlesme=" + HexFormat.of().formatHex(hash, 0, 6);
    }
}
