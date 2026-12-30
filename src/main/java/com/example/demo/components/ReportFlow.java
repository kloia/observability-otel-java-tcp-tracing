package com.example.demo.components;

import static com.example.demo.components.Support.async;
import static com.example.demo.components.Support.io;
import static com.example.demo.components.Support.unknown;

import com.example.demo.ComponentCaller;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.zip.GZIPOutputStream;

/** Gun sonu raporu: verileri PARALEL toplar, CSV uretir, sikistirir. */
final class ReportFlow {

    private ReportFlow() {}

    static void register() {
        ComponentCaller.register("REPORT", ReportFlow::report);
        ComponentCaller.register("EXPORT", ReportFlow::export);
        ComponentCaller.register("ARCHIVE", ReportFlow::archive);
    }

    private static String report(String op, String raw) throws Exception {
        if (!op.equals("daily")) throw unknown("REPORT", op);
        List<Callable<String>> queries = List.of(
                () -> ComponentCaller.call("LEDGER", "summary", raw),
                () -> ComponentCaller.call("ACCOUNT", "summary", raw),
                () -> ComponentCaller.call("STOCK", "summary", raw));
        StringBuilder data = new StringBuilder();
        for (Future<String> f : Support.POOL.invokeAll(queries)) {
            data.append(f.get()).append(';');
        }
        String csv = ComponentCaller.call("EXPORT", "csv", data.toString());
        String archive = ComponentCaller.call("ARCHIVE", "gzip", csv);
        async("NOTIFY", "email", raw);
        return "RAPOR_HAZIR," + archive;
    }

    private static String export(String op, String raw) throws Exception {
        if (!op.equals("csv")) throw unknown("EXPORT", op);
        io(20, 50);
        StringBuilder csv = new StringBuilder("alan,deger|");
        for (String part : raw.split("[;,]")) {
            csv.append(part.replace('=', ',')).append('|');
        }
        return csv.toString();
    }

    private static String archive(String op, String raw) throws Exception {
        if (!op.equals("gzip")) throw unknown("ARCHIVE", op);
        io(15, 40);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(raw.getBytes(StandardCharsets.UTF_8));
        }
        return "boyut=" + out.size();
    }
}
