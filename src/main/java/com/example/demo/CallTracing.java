package com.example.demo; // <-- kendi paket adiniz

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanBuilder;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;

import java.util.concurrent.ExecutorService;

/**
 * ComponentCaller.call() icin OpenTelemetry sarmalayicisi. Uygulamaya eklenecek tek dosya budur.
 *
 * Kullanim (ComponentCaller.call icinde):
 *   return CallTracing.trace(componentAdi, operasyon, () -> mevcutKod(...));
 *
 * Telemetry.start() cagrilmadiysa span uretmez, sadece mevcut kodu calistirir.
 */
public final class CallTracing {

    /** none: span yok | single: servis ayrimi yok | service: her component ayri servis */
    private static final String MODE = env("APP_TRACE_MODE", "service");
    /** Instana'nin cagri basina servis adi icin okudugu etiket. */
    private static final String SERVICE_TAG = env("APP_SERVICE_TAG", "service");

    @FunctionalInterface
    public interface Call<T, E extends Exception> {
        T run() throws E;
    }

    private CallTracing() {}

    /**
     * @param component sabit component adi. Icinde musteri no, islem no gibi degisken deger OLMAMALI;
     *                  her farkli deger Instana'da yeni bir servis olur.
     */
    public static <T, E extends Exception> T trace(String component, String operation, Call<T, E> call) throws E {
        if ("none".equals(MODE)) {
            return call.run();
        }
        String name = component == null || component.isEmpty() ? "UNKNOWN" : component;

        SpanBuilder entry = span(name + "." + operation, SpanKind.SERVER)
                .setAttribute("app.component", name)
                .setAttribute("app.operation", operation);
        if ("service".equals(MODE)) {
            entry.setAttribute(SERVICE_TAG, name); // <-- ayri servis olmasini saglayan satir
        }

        // Aktif span yoksa istek disaridan (TCP) gelmistir: yalnizca entry span.
        if (!Span.current().getSpanContext().isValid()) {
            return run(entry, call);
        }
        // Aktif span varsa bir component digerini cagiriyordur: exit + entry span.
        // entry, run() icinde baslatildigi icin exit'in altina baglanir.
        SpanBuilder exit = span("call " + name, SpanKind.CLIENT).setAttribute("app.target", name);
        return run(exit, () -> run(entry, call));
    }

    /**
     * Baska thread'e verilen islerin ayni trace icinde kalmasi icin thread pool'u sarar.
     * Component cagrisi yapan her pool bir kez bununla sarilmalidir.
     */
    public static ExecutorService wrap(ExecutorService executor) {
        return Context.taskWrapping(executor);
    }

    private static <T, E extends Exception> T run(SpanBuilder builder, Call<T, E> call) throws E {
        Span span = builder.startSpan();
        try (Scope ignored = span.makeCurrent()) {
            return call.run();
        } catch (Throwable t) {
            span.recordException(t);
            span.setStatus(StatusCode.ERROR, String.valueOf(t.getMessage()));
            throw t;
        } finally {
            span.end();
        }
    }

    private static SpanBuilder span(String name, SpanKind kind) {
        return GlobalOpenTelemetry.getTracer("component-caller").spanBuilder(name).setSpanKind(kind);
    }

    private static String env(String key, String defaultValue) {
        String value = System.getenv(key);
        return value == null || value.trim().isEmpty() ? defaultValue : value;
    }
}
