# Trace in-process components as separate services with OpenTelemetry

[Türkçe](README.tr.md)

A reference application (Java 17) that shows how to trace each component inside a single JVM under its own service name, in an application that talks raw TCP.

## The problem

- The application uses raw TCP, not HTTP.
- All requests run in one JVM and go through a shared `ComponentCaller.call()` method.
- That method calls hundreds of different components, and components can call each other.
- From the outside everything looks like one service, so you cannot tell which component is slow or failing.
- The goal is to see each component as a separate service with its own call count, latency, errors and dependencies.

This repository rebuilds that structure on a small scale (226 components) and shows a solution.

## Scenario: 5 flows, 26 internal services

Every TCP request enters through the same `ComponentCaller.call()` method and follows a different flow.

| TCP request | Internal services called |
|---|---|
| `ORDER\|create` | CUSTOMER, PRICING, STOCK, PAYMENT (-> FRAUD, LEDGER), SHIPPING, NOTIFY |
| `ORDER\|cancel` | STOCK, PAYMENT (-> LEDGER) |
| `TRANSFER\|send` | LIMIT, FRAUD, ACCOUNT, FX (foreign currency only), LEDGER, AUDIT, NOTIFY |
| `LOAN\|apply` | CUSTOMER, CREDIT_SCORE (-> BUREAU), RISK, LOAN_PLAN, DOCUMENT, AUDIT |
| `CARD\|authorize` | CARD_VAULT, LIMIT, FRAUD, ACCOUNT, LEDGER, POINTS |
| `REPORT\|daily` | LEDGER, ACCOUNT, STOCK (in parallel), EXPORT, ARCHIVE, NOTIFY |
| `CMP_001` ... `CMP_200` | Simple units that stand in for hundreds of components |

The demo includes these cases on purpose:

- **Shared services:** FRAUD, LEDGER and ACCOUNT are called from more than one flow.
- **A slow service:** BUREAU takes 120-300 ms.
- **Errors:** limit exceeded, out of stock, suspicious transaction. An error also shows up in the services that called the failing one.
- **Other threads:** NOTIFY runs in the background and the REPORT queries run in parallel.
- **Several operations in one service:** ACCOUNT has debit, credit and summary.

## The solution

There is no external OpenTelemetry agent; the SDK runs inside the application. The business code of the components does not change. Three additions are enough:

- A `Telemetry.start()` call at startup
- One line in the shared `call()` method
- Wrapping the thread pools that call components

The line in the shared method:

```java
public static String call(String component, String operation, String payload) throws Exception {
    return CallTracing.trace(component, operation, () -> invoke(component, operation, payload));
}
```

How it works:

1. `CallTracing` opens a `SERVER` (entry) span for the target component.
2. If the caller is another component, it first opens a `CLIENT` (exit) span that belongs to the caller. This creates the dependency between services.
3. In OpenTelemetry, `service.name` is normally set once per process. `Telemetry` replaces it at export time with the name of the component that owns the span, so one JVM reports many services.

`service.name` is the standard OpenTelemetry service attribute. No vendor-specific tag is used.

| File | Purpose |
|---|---|
| `CallTracing.java` | **Use this as a reference.** Opens the spans and wraps thread pools. |
| `Telemetry.java` | **Use this as a reference.** Starts the OpenTelemetry SDK and sets `service.name` per component. |
| `ComponentCaller.java` | Shows the one-line usage. |
| `components/` | Flows and internal services. Contains no span code. |
| `TcpServer.java`, `LoadClient.java` | TCP server and load-generating client. |

## Test results

Run on JDK 17 without an external agent, 45 seconds per mode. The spans the application sent over OTLP were captured and counted.

| `APP_TRACE_MODE` | Spans | Services | Meaning |
|---|---|---|---|
| `none` | 0 | 0 | Tracing off |
| `single` | 12,893 | 1 | Spans exist, all under one service |
| `service` (default) | 12,910 | 135 | All 26 internal services + the 109 CMP units called in that time |

In `service` mode there were 34 distinct dependencies between internal services and no spans with a missing parent.

> The service count is the number of distinct `service.name` values in the exported data.

## Running it

**1. OTLP receiver.** An OpenTelemetry Collector or a tracing backend that accepts OTLP/HTTP must be listening on `http://localhost:4318`.

**2. Build**

```
mvn clean package
```

The OpenTelemetry libraries come in as Maven dependencies and are copied to `target/lib`. There is nothing else to download. If you move the jar, move the `lib` folder with it.

**3. Start**

```
java -jar target/otel-single-jvm-services-demo.jar
```

The defaults are in `Telemetry.java` and can be changed with `-D`:

| Property | Default |
|---|---|
| `otel.service.name` | `demo-app` (used in `single` mode and for spans that belong to no component) |
| `otel.exporter.otlp.endpoint` | `http://localhost:4318` |
| `otel.exporter.otlp.protocol` | `http/protobuf` |

If the OTLP receiver is on another machine, add `-Dotel.exporter.otlp.endpoint=http://<host>:4318`. The application generates its own TCP load; press Ctrl+C to stop it.

To send requests by hand, append `server` to the command and write lines to port 9000, for example:

```
TRANSFER|send|musteri=1;alici=2;tutar=1000;doviz=USD
```

The payload keys are in Turkish: `musteri` = customer, `alici` = recipient, `tutar` = amount, `doviz` = currency.

**Switching modes**

- Linux: `export APP_TRACE_MODE=single`
- Windows cmd: `set APP_TRACE_MODE=single`
- PowerShell: `$env:APP_TRACE_MODE="single"`

## What to check in your backend

- [ ] ORDER, TRANSFER, LOAN, CARD, REPORT and the internal services appear separately
- [ ] PAYMENT and FRAUD have their own call count, latency and error rate
- [ ] The chains ORDER -> PAYMENT -> FRAUD and LOAN -> CREDIT_SCORE -> BUREAU are correct
- [ ] FRAUD is called by PAYMENT, TRANSFER and CARD
- [ ] BUREAU stands out as one of the slowest services
- [ ] NOTIFY is part of the same trace

## Adding it to your own application

1. Add the OpenTelemetry BOM and the three dependencies from `pom.xml`: `opentelemetry-api`, `opentelemetry-sdk-extension-autoconfigure`, `opentelemetry-exporter-otlp`.
2. Copy `CallTracing.java` and `Telemetry.java` and change the package name.
3. Call `Telemetry.start()` once at startup, before the first request.
4. Move the existing body of your shared call method into a separate method and wrap it with `CallTracing.trace(...)`.
5. Wrap the thread pools that call components: `CallTracing.wrap(Executors.newFixedThreadPool(8))`.

If the SDK cannot start or the OTLP receiver is unreachable, the application keeps running. An error is logged and the spans that could not be sent are lost.

Things to watch for:

- **Component names must be fixed.** If a name contains a transaction or customer number, every value becomes a new service.
- **Errors reported through return codes look successful.** Only exceptions count as errors, so check return codes separately.
- **Threads:** a call that runs in an unwrapped pool appears as a separate trace and loses its link to the caller. For `new Thread(...)`, use `Context.current().wrap(runnable)`.
- **No automatic instrumentation:** JDBC, Kafka and HTTP client calls do not appear by themselves. Only calls wrapped with `CallTracing` are traced.
- **Another tracing agent in the same JVM** (including the OpenTelemetry Java agent) can interfere. Turn one of them off.
- **Components reached over TCP** instead of a direct Java call are not linked automatically. The trace ID must travel inside the message, which this demo does not cover.

## Limits

- CPU, heap and GC cannot be split per component because the JVM is shared.
- Span volume grows quickly: a successful order produces 17 spans and a card authorization 13 (1 entry + 2 per internal call). Load-test with real traffic before going to production.
