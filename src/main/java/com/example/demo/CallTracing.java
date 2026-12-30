package com.example.demo; // <-- kendi paket adiniz

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanBuilder;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;

import java.util.concurrent.ExecutorService;

/**
 * Component cagrilari icin OpenTelemetry sarmalayicisi.
 *
 * Kullanim (ortak call() metodunun icinde):
 *   return CallTracing.trace(componentAdi, operasyon, () -> mevcutKod(...));
 *
 * Telemetry.start() cagrilmadiysa span uretmez, sadece mevcut kodu calistirir.
 */
public final class CallTracing {

    /** Span'in hangi servise ait oldugu. Telemetry bunu gonderirken service.name degerine cevirir. */
    static final AttributeKey<String> SERVICE = AttributeKey.stringKey("app.service");

    /** none: span yok | single: servis ayrimi yok | service: her component ayri servis */
    private static final String MODE = env("APP_TRACE_MODE", "service");
    private static final ContextKey<String> CURRENT_COMPONENT = ContextKey.named("current-component");

    @FunctionalInterface
    public interface Call<T, E extends Exception> {
        T run() throws E;
    }

    private CallTracing() {}

    /**
     * @param component sabit component adi. Icinde musteri no, islem no gibi degisken deger OLMAMALI;
     *                  her farkli deger yeni bir servis olur.
     */
    public static <T, E extends Exception> T trace(String component, String operation, Call<T, E> call) throws E {
        if ("none".equals(MODE)) {
            return call.run();
        }
        String name = component == null || component.isEmpty() ? "UNKNOWN" : component;
        String caller = Context.current().get(CURRENT_COMPONENT);

        SpanBuilder entry = span(name + "." + operation, SpanKind.SERVER, name)
                .setAttribute("app.component", name)
                .setAttribute("app.operation", operation);

        // Cagiran component yoksa istek disaridan (TCP) gelmistir: yalnizca entry span.
        if (caller == null) {
            return run(entry, name, call);
        }
        // Bir component digerini cagiriyor: exit span CAGIRANA, entry span HEDEFE aittir.
        // entry, run() icinde baslatildigi icin exit'in altina baglanir.
        SpanBuilder exit = span("call " + name, SpanKind.CLIENT, caller).setAttribute("app.target", name);
        return run(exit, caller, () -> run(entry, name, call));
    }

    /**
     * Baska thread'e verilen islerin ayni trace icinde kalmasi icin thread pool'u sarar.
     * Component cagrisi yapan her pool bir kez bununla sarilmalidir.
     */
    public static ExecutorService wrap(ExecutorService executor) {
        return Context.taskWrapping(executor);
    }

    private static <T, E extends Exception> T run(SpanBuilder builder, String component, Call<T, E> call) throws E {
        Span span = builder.startSpan();
        try (Scope ignored = Context.current().with(span).with(CURRENT_COMPONENT, component).makeCurrent()) {
            return call.run();
        } catch (Throwable t) {
            span.recordException(t);
            span.setStatus(StatusCode.ERROR, String.valueOf(t.getMessage()));
            throw t;
        } finally {
            span.end();
        }
    }

    private static SpanBuilder span(String name, SpanKind kind, String service) {
        SpanBuilder builder = GlobalOpenTelemetry.getTracer("component-caller").spanBuilder(name).setSpanKind(kind);
        return "service".equals(MODE) ? builder.setAttribute(SERVICE, service) : builder;
    }

    private static String env(String key, String defaultValue) {
        String value = System.getenv(key);
        return value == null || value.trim().isEmpty() ? defaultValue : value;
    }
}
