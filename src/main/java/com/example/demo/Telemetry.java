package com.example.demo; // <-- kendi paket adiniz

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.autoconfigure.AutoConfiguredOpenTelemetrySdk;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.data.DelegatingSpanData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SpanExporter;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceConfigurationError;
import java.util.concurrent.ConcurrentHashMap;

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
        defaults.put("otel.service.name", "demo-app"); // component'e ait olmayan span'ler icin
        defaults.put("otel.exporter.otlp.protocol", "http/protobuf");
        defaults.put("otel.exporter.otlp.endpoint", "http://localhost:4318");
        defaults.put("otel.metrics.exporter", "none");
        defaults.put("otel.logs.exporter", "none");
        try {
            AutoConfiguredOpenTelemetrySdk.builder()
                    .addPropertiesSupplier(() -> defaults)
                    .addSpanExporterCustomizer((exporter, config) -> new ServiceNameExporter(exporter))
                    .setResultAsGlobal()
                    .build(); // kapanista bekleyen span'leri gonderen shutdown hook'u da ekler
        } catch (RuntimeException | LinkageError | ServiceConfigurationError e) {
            // Izleme baslamazsa uygulama yine de calismaya devam eder.
            System.err.println("OpenTelemetry baslatilamadi, izleme kapali: " + e);
        }
    }

    /**
     * service.name normalde process basina tektir. Bu sinif, span gonderilirken service.name degerini
     * o span'in ait oldugu component adiyla degistirir. Boylece tek JVM'den birden fazla servis cikar.
     */
    private static final class ServiceNameExporter implements SpanExporter {

        private static final AttributeKey<String> SERVICE_NAME = AttributeKey.stringKey("service.name");

        private final SpanExporter delegate;
        private final Map<String, Resource> resources = new ConcurrentHashMap<>();

        ServiceNameExporter(SpanExporter delegate) {
            this.delegate = delegate;
        }

        @Override
        public CompletableResultCode export(Collection<SpanData> spans) {
            List<SpanData> result = new ArrayList<>(spans.size());
            for (SpanData span : spans) {
                String service = span.getAttributes().get(CallTracing.SERVICE);
                result.add(service == null ? span : new ServiceSpan(span, resourceFor(service, span.getResource())));
            }
            return delegate.export(result);
        }

        private Resource resourceFor(String service, Resource original) {
            return resources.computeIfAbsent(service,
                    name -> Resource.create(
                            original.getAttributes().toBuilder().put(SERVICE_NAME, name).build(),
                            original.getSchemaUrl()));
        }

        @Override
        public CompletableResultCode flush() {
            return delegate.flush();
        }

        @Override
        public CompletableResultCode shutdown() {
            return delegate.shutdown();
        }
    }

    private static final class ServiceSpan extends DelegatingSpanData {

        private final Resource resource;

        ServiceSpan(SpanData delegate, Resource resource) {
            super(delegate);
            this.resource = resource;
        }

        @Override
        public Resource getResource() {
            return resource;
        }
    }
}
