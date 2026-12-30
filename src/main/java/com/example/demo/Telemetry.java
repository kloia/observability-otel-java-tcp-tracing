package com.example.demo; // <-- kendi paket adiniz

import io.opentelemetry.sdk.autoconfigure.AutoConfiguredOpenTelemetrySdk;

import java.util.HashMap;
import java.util.Map;
import java.util.ServiceConfigurationError;

/**
 * OpenTelemetry SDK'sini uygulamanin icinde baslatir. Harici javaagent gerekmez.
 * Uygulama acilirken, ilk istekten ONCE bir kez Telemetry.start() cagrilir.
 *
 * Asagidakiler varsayilandir; -D parametresi veya ortam degiskeni ile degistirilebilir
 * (ornek: -Dotel.exporter.otlp.endpoint=... veya OTEL_EXPORTER_OTLP_ENDPOINT).
 */
public final class Telemetry {

    private Telemetry() {}

    public static void start() {
        Map<String, String> defaults = new HashMap<>();
        defaults.put("otel.service.name", "demo-app");
        defaults.put("otel.exporter.otlp.protocol", "http/protobuf");
        defaults.put("otel.exporter.otlp.endpoint", "http://localhost:4318"); // Instana agent
        defaults.put("otel.metrics.exporter", "none");
        defaults.put("otel.logs.exporter", "none");
        try {
            AutoConfiguredOpenTelemetrySdk.builder()
                    .addPropertiesSupplier(() -> defaults)
                    .setResultAsGlobal()
                    .build(); // kapanista bekleyen span'leri gonderen shutdown hook'u da ekler
        } catch (RuntimeException | LinkageError | ServiceConfigurationError e) {
            // Izleme baslamazsa uygulama yine de calismaya devam eder.
            System.err.println("OpenTelemetry baslatilamadi, izleme kapali: " + e);
        }
    }
}
