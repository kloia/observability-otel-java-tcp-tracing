# OpenTelemetry ile tek process içindeki işlemleri ayrı servisler olarak izleme

Ham TCP ile çalışan bir Java uygulamasında, aynı process içindeki her component'i kendi servis adıyla izlemek için referans uygulama (Java 17).

## Problem

- Uygulama ham TCP ile çalışıyor, HTTP yok.
- Bütün istekler tek JVM'de, ortak `ComponentCaller.call()` metodundan geçiyor.
- Bu metot yüzlerce farklı component'i çağırıyor, component'ler de birbirini çağırabiliyor.
- Dışarıdan bakınca hepsi tek servis görünüyor; hangi component'in yavaş veya hatalı olduğu anlaşılmıyor.
- İstenen: her component'i kendi çağrı sayısı, süresi, hatası ve ilişkileriyle ayrı servis olarak görmek.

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

Harici OpenTelemetry agent'ı yoktur; SDK uygulamanın içindedir. Component'lere dokunulmaz. Ortak noktaya tek satır eklenir:

```java
public static String call(String component, String operation, String payload) throws Exception {
    return CallTracing.trace(component, operation, () -> invoke(component, operation, payload));
}
```

`CallTracing` her çağrıda:

1. Hedef component için `SERVER` (entry) span açar ve `service` etiketine component adını yazar.
2. Çağıran başka bir component ise önce bir `CLIENT` (exit) span açar. Servisler arası ilişki buradan oluşur.

| Dosya | Görevi |
|---|---|
| `CallTracing.java` | **Referans alınacak dosya.** Span'leri açar, thread pool'u sarar. |
| `Telemetry.java` | **Referans alınacak dosya.** OpenTelemetry SDK'sını uygulama içinde başlatır. |
| `ComponentCaller.java` | Tek satırlık kullanım örneği. |
| `components/` | İş akışları ve iç servisler. Span kodu içermez. |
| `TcpServer.java`, `LoadClient.java` | TCP server ve yük üreten client. |

## Test sonucu

JDK 17 ile, harici agent olmadan, mod başına 45 saniye. Uygulamanın OTLP ile gönderdiği span'ler yakalanıp sayıldı.

| `APP_TRACE_MODE` | Span | Servis | Anlamı |
|---|---|---|---|
| `none` | 0 | 0 | İzleme kapalı |
| `single` | 12.768 | 1 | Span var, hepsi tek servis |
| `service` (varsayılan) | 13.160 | 126 | 26 iç servisin tamamı + o sürede çağrılan 100 CMP |

`service` modunda iç servisler arasında 34 farklı çağrı ilişkisi oluştu. Üst span'i eksik kayıt yok.

> Servis sayısı, span'lerdeki `service` etiketinden hesaplandı; bir izleme aracının arayüzünden alınmadı.

### Servis adı izleme aracında nasıl görünür?

Bütün span'ler aynı process'ten çıktığı için OpenTelemetry'nin standart `service.name` değeri hepsinde aynıdır (`demo-app`). Component adı, span üzerindeki `service` etiketindedir.

- Aracınız servis adını span etiketinden alabiliyorsa her component ayrı servis olarak görünür.
- Aracınız yalnızca `service.name` değerine bakıyorsa component'ler tek servis altında kalır; `service` etiketine göre filtreleyip gruplayabilirsiniz.

Aracınız farklı bir etiket adı bekliyorsa `APP_SERVICE_TAG` ortam değişkeniyle kod değiştirmeden ayarlayın.

## Çalıştırma

**1. OTLP alıcısı.** `http://localhost:4318` adresinde OTLP/HTTP kabul eden bir OpenTelemetry Collector veya izleme aracı çalışıyor olmalı.

**2. Derleme**

```
mvn clean package
```

OpenTelemetry kütüphaneleri Maven bağımlılığı olarak gelir ve `target/lib` klasörüne kopyalanır. Ayrıca bir şey indirmek gerekmez. Jar'ı başka yere taşırsanız `lib` klasörünü de yanına koyun.

**3. Başlatma**

```
java -jar target/otel-single-jvm-services-demo.jar
```

Varsayılan ayarlar `Telemetry.java` içindedir ve `-D` ile değiştirilebilir:

| Parametre | Varsayılan |
|---|---|
| `otel.service.name` | `demo-app` |
| `otel.exporter.otlp.endpoint` | `http://localhost:4318` |
| `otel.exporter.otlp.protocol` | `http/protobuf` |

OTLP alıcısı başka makinedeyse `-Dotel.exporter.otlp.endpoint=http://<adres>:4318` ekleyin. Uygulama TCP yükünü kendisi üretir, Ctrl+C ile durur.

Elle istek göndermek için sona `server` ekleyip 9000 portuna satır yazın, örneğin:

```
TRANSFER|send|musteri=1;alici=2;tutar=1000;doviz=USD
```

**Mod değiştirme**

- Linux: `export APP_TRACE_MODE=single`
- Windows cmd: `set APP_TRACE_MODE=single`
- PowerShell: `$env:APP_TRACE_MODE="single"`

## Kontrol listesi

- [ ] ORDER, TRANSFER, LOAN, CARD, REPORT ve iç servisler ayrı ayrı görünüyor
- [ ] PAYMENT ve FRAUD için çağrı sayısı, süre ve hata oranı ayrı
- [ ] ORDER -> PAYMENT -> FRAUD ve LOAN -> CREDIT_SCORE -> BUREAU ilişkileri doğru
- [ ] FRAUD hem PAYMENT, hem TRANSFER, hem CARD tarafından çağrılıyor görünüyor
- [ ] BUREAU en yavaş servislerden biri olarak öne çıkıyor
- [ ] NOTIFY aynı trace içinde

## Kendi uygulamanıza ekleme

1. `pom.xml` içindeki OpenTelemetry BOM'unu ve üç bağımlılığı ekleyin: `opentelemetry-api`, `opentelemetry-sdk-extension-autoconfigure`, `opentelemetry-exporter-otlp`.
2. `CallTracing.java` ve `Telemetry.java` dosyalarını kopyalayın, paket adını değiştirin.
3. Uygulama açılırken, ilk istekten önce bir kez `Telemetry.start()` çağırın.
4. `ComponentCaller.call()` içindeki mevcut kodu ayrı bir metoda taşıyıp `CallTracing.trace(...)` ile sarın.
5. Component çağrısı yapan thread pool'ları sarın: `CallTracing.wrap(Executors.newFixedThreadPool(8))`.

SDK başlatılamazsa veya OTLP alıcısına ulaşılamazsa uygulama çalışmaya devam eder; loga hata yazılır, o sırada gönderilemeyen span'ler kaybolur.

Dikkat edilecekler:

- **Component adı sabit olmalı.** İçinde işlem veya müşteri numarası olursa her değer yeni bir servis olur.
- **Hata dönüş koduyla bildiriliyorsa** başarılı görünür. Yalnızca exception'lar hata sayılır; dönüş kodu ayrıca kontrol edilmeli.
- **Thread geçişi:** Sarılmayan bir pool'da çalışan çağrı ayrı bir trace olarak görünür ve çağıranla ilişkisi kopar. `new Thread(...)` için `Context.current().wrap(runnable)` kullanın.
- **Otomatik izleme yok:** JDBC, Kafka, HTTP client gibi çağrılar kendiliğinden görünmez; yalnızca `CallTracing` ile sarılan çağrılar izlenir.
- **Aynı JVM'de başka bir tracing agent'ı varsa** (OpenTelemetry Java agent dahil) birini kapatın. İki tracer birbirine karışabilir.
- **Component'e TCP ile gidiliyorsa** (doğrudan Java çağrısı değilse) ilişki kendiliğinden kurulmaz; trace ID'nin mesaj içinde taşınması gerekir. Bu örnekte yoktur.

## Sınırlar

- CPU, heap ve GC component bazında ayrılmaz; JVM ortaktır.
- Span sayısı hızla artar: başarılı bir sipariş 17, kart provizyonu 13 span üretir (1 giriş + iç çağrı x 2). Canlıya almadan önce gerçek hacimle yük testi yapın.
