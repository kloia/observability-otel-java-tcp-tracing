# Tek JVM içindeki component'leri Instana'da ayrı servis olarak izleme

OpenTelemetry ile hazırlanmış referans uygulama (Java 17).

## Problem

- Uygulama ham TCP ile çalışıyor, HTTP yok.
- Bütün istekler tek JVM'de, ortak `ComponentCaller.call()` metodundan geçiyor.
- Bu metot yüzlerce farklı component'i çağırıyor, component'ler de birbirini çağırabiliyor.
- İstenen: her component'i Instana'da kendi çağrı sayısı, süresi, hatası ve ilişkileriyle ayrı servis olarak görmek.

Bu repo aynı yapıyı küçük ölçekte yeniden kurar (226 component) ve çözümü gösterir.

## Senaryo: 5 iş akışı, 26 iç servis

Her TCP isteği aynı `ComponentCaller.call()` metodundan girer, farklı bir akışa gider.

| TCP isteği | Çağrılan iç servisler |
|---|---|
| `ORDER\|create` | CUSTOMER, PRICING, STOCK, PAYMENT (-> FRAUD, LEDGER), SHIPPING, NOTIFY |
| `ORDER\|cancel` | STOCK, PAYMENT (-> LEDGER) |
| `TRANSFER\|send` | LIMIT, FRAUD, ACCOUNT, FX (dövizse), LEDGER, AUDIT, NOTIFY |
| `LOAN\|apply` | CUSTOMER, CREDIT_SCORE (-> BUREAU), RISK, LOAN_PLAN, DOCUMENT, AUDIT |
| `CARD\|authorize` | CARD_VAULT, LIMIT, FRAUD, ACCOUNT, LEDGER, POINTS |
| `REPORT\|daily` | LEDGER, ACCOUNT, STOCK (paralel), EXPORT, ARCHIVE, NOTIFY |
| `CMP_001` ... `CMP_200` | Yüzlerce component'i temsil eden basit birimler |

Farklı durumlar özellikle eklendi:

- **Ortak servisler:** FRAUD, LEDGER ve ACCOUNT birden fazla akıştan çağrılır.
- **Yavaş servis:** BUREAU 120-300 ms sürer.
- **Hatalar:** limit aşımı, stok yetersizliği, şüpheli işlem. Hata, onu çağıran servislerde de görünür.
- **Farklı thread:** NOTIFY arka planda, REPORT sorguları paralel çalışır.
- **Aynı serviste birden fazla operasyon:** ACCOUNT için debit, credit, summary.

## Çözüm

Component'lere dokunulmaz. Ortak noktaya tek satır eklenir:

```java
public static String call(String component, String operation, String payload) throws Exception {
    return CallTracing.trace(component, operation, () -> invoke(component, operation, payload));
}
```

`CallTracing` her çağrıda:

1. Hedef component için `SERVER` (entry) span açar ve `service` etiketine component adını yazar. Instana servis adını bu etiketten alır.
2. Çağıran başka bir component ise önce bir `CLIENT` (exit) span açar. Servisler arası ilişki buradan oluşur.

| Dosya | Görevi |
|---|---|
| `CallTracing.java` | **Referans alınacak dosya.** OpenTelemetry kodunun tamamı burada. |
| `ComponentCaller.java` | Tek satırlık kullanım örneği. |
| `components/` | İş akışları ve iç servisler. OpenTelemetry kodu içermez. |
| `TcpServer.java`, `LoadClient.java` | TCP server ve yük üreten client. |

## Test sonucu

JDK 17 ve OpenTelemetry Java agent 2.34.0 ile, mod başına 45 saniye. Agent'ın OTLP ile gönderdiği span'ler yakalanıp sayıldı.

| `APP_TRACE_MODE` | Span | Servis | Anlamı |
|---|---|---|---|
| `none` | 0 | 0 | OTel agent ham TCP için kendiliğinden span üretmiyor |
| `single` | 12.700 | 1 | Span var, hepsi tek servis |
| `service` (varsayılan) | 13.051 | 136 | 26 iç servisin tamamı + o sürede çağrılan 110 CMP |

`service` modunda iç servisler arasında 34 farklı çağrı ilişkisi oluştu. Üst span'i eksik kayıt yok.

> Servis sayısı, span'lerdeki `service` etiketinden hesaplandı. Instana arayüzündeki görünüm bu tabloya dahil değildir; aşağıdaki kontrol listesiyle doğrulanmalıdır.

## Çalıştırma

**1. Instana host agent.** `configuration.yaml` içinde OTLP açık olmalı:

```yaml
com.instana.plugin.opentelemetry:
  grpc:
    enabled: true
  http:
    enabled: true
```

JVM'de `INSTANA_SERVICE_NAME` tanımlı **olmamalı**. `service` etiketinden önceliklidir; tanımlıysa bütün component'ler tek servis görünür.

**2. Derleme**

```
mvn clean package
```

**3. OpenTelemetry Java agent.** `opentelemetry-javaagent.jar` dosyasını proje klasörüne indirin:
https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases

**4. Başlatma** (Windows ve Linux'ta aynı, tek satır)

```
java -javaagent:opentelemetry-javaagent.jar -Dinstana.java.tracer.enabled=false -Dotel.service.name=demo-app -Dotel.exporter.otlp.endpoint=http://localhost:4318 -Dotel.metrics.exporter=none -Dotel.logs.exporter=none -jar target/otel-single-jvm-services-demo.jar
```

Instana agent başka makinedeyse `localhost` yerine adresini yazın. Uygulama TCP yükünü kendisi üretir, Ctrl+C ile durur.

Elle istek göndermek için sona `server` ekleyip 9000 portuna satır yazın, örneğin:

```
TRANSFER|send|musteri=1;alici=2;tutar=1000;doviz=USD
```

**Mod değiştirme**

- Linux: `export APP_TRACE_MODE=single`
- Windows cmd: `set APP_TRACE_MODE=single`
- PowerShell: `$env:APP_TRACE_MODE="single"`

## Instana'da kontrol listesi

- [ ] Services ekranında ORDER, TRANSFER, LOAN, CARD, REPORT ve iç servisler ayrı ayrı görünüyor
- [ ] PAYMENT ve FRAUD için Calls, Latency ve Errors ayrı
- [ ] ORDER -> PAYMENT -> FRAUD ve LOAN -> CREDIT_SCORE -> BUREAU ilişkileri doğru
- [ ] FRAUD hem PAYMENT, hem TRANSFER, hem CARD tarafından çağrılıyor görünüyor
- [ ] BUREAU en yavaş servislerden biri olarak öne çıkıyor
- [ ] NOTIFY aynı trace içinde

Servisler ayrılmazsa: her span'de `app.component` etiketi de var; bu etiketle bir custom service rule tanımlamayı deneyin. `APP_SERVICE_TAG` ortam değişkeni, etiket adını kod değiştirmeden değiştirir.

## Kendi uygulamanıza ekleme

1. `io.opentelemetry:opentelemetry-api` bağımlılığını ekleyin (sürüm için `pom.xml`).
2. `CallTracing.java` dosyasını kopyalayın, paket adını değiştirin.
3. `ComponentCaller.call()` içindeki mevcut kodu ayrı bir metoda taşıyıp `CallTracing.trace(...)` ile sarın.
4. JVM'i yukarıdaki `-javaagent` ve `-D` parametreleriyle başlatın.

`-javaagent` olmadan `CallTracing` span üretmez, uygulama normal çalışır.

Dikkat edilecekler:

- **Component adı sabit olmalı.** İçinde işlem veya müşteri numarası olursa her değer yeni bir servis olur.
- **Hata dönüş koduyla bildiriliyorsa** Instana'da başarılı görünür. Yalnızca exception'lar hata sayılır; dönüş kodu ayrıca kontrol edilmeli.
- **Thread geçişi:** `ExecutorService` için context'i agent taşır. `new Thread(...)` için `Context.current().wrap(runnable)` kullanın.
- **Component'e TCP ile gidiliyorsa** (doğrudan Java çağrısı değilse) ilişki kendiliğinden kurulmaz; trace ID'nin mesaj içinde taşınması gerekir. Bu örnekte yoktur.

## Sınırlar

- CPU, heap ve GC component bazında ayrılmaz; JVM ortaktır.
- Span sayısı hızla artar: başarılı bir sipariş 17, kart provizyonu 13 span üretir (1 giriş + iç çağrı x 2). Canlıya almadan önce gerçek hacimle yük testi yapın.
