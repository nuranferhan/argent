# ARGENT - Paper Trading Platform

[![CI](https://github.com/nuranferhan/argent/actions/workflows/ci.yml/badge.svg)](https://github.com/nuranferhan/argent/actions/workflows/ci.yml)  **Kotlin · Ktor · PostgreSQL · Redis · RabbitMQ · Compose Desktop · Android · Docker**
> **Güncel sürüm:**
[▶️ ARGENT videosu v.2 (05.12.26)](https://drive.google.com/file/d/1M4eD6zcNtsC-pBTG_un-pzXYe31tpteN/view?usp=sharing)
[📄 Terminal Eklemeleri v.2 (31.12.26)](https://drive.google.com/file/d/1bIcQto-zSfF9NnQAaG7WdheGULToo1o-/view?usp=sharing)

> **Eski sürümler:**
[▶️ ARGENT videosu v.1 (06.11.26)](https://drive.google.com/file/d/1ggblq9ZRIR5iLo2keZh55Y5WGbn2pvzC/view?usp=sharing)

ARGENT, kripto ve çoklu varlık piyasalarında emir yaşam döngüsünü, portföyü ve çift girişli muhasebeyi tek uygulamada deneyimleten bir **paper trading platformudur**. Gerçek aracı kuruma emir göndermez; emirler ARGENT eşleştirme motorunda işlenir. Gerçek para, para yatırma veya çekme yoktur; yeni hesaplara sanal bakiye tanımlanır.

**İşlem:** Kullanıcı kripto, BIST ve ABD hisseleri, fonlarda piyasa, limit, IOC, FOK, stop, stop-limit, trailing stop ve OCO emirleri verir. Kısmi dolumları, iptalleri ve emir geçmişini izler. Emir defteri, fiyat ve portföy WebSocket ile canlı akar. Emirler gönderilmeden önce sunucu tarafında risk kontrollerinden geçer. Her eşleşme ve bakiye hareketi çift girişli ledger'a yazılır. İzleme listeleri, fiyat alarmları ve her işleme not eklenebilen işlem günlüğü bulunur.

**Analiz ve portföy:** Grafiklerde SMA, EMA, RSI, MACD, Bollinger ve VWAP göstergeleri kullanılır. Performans panosu getiri ve işlem istatistiklerini ledger kayıtlarından hesaplar. Daporlar PDF ve CSV olarak dışa aktarılır. Hesap başına birden fazla portföy/çalışma alanı açılabilir. Çalışma alanlarına üye davet edilir ve roller atanır. Paper hesabı istenildiğinde sıfırlanır. Resmî kaynaklardan (Federal Reserve, SEC, ECB, TCMB) haber başlıkları sunulur.

**Öğrenme ve topluluk:** Seviyeli eğitim dersleri ve sınavlar, XP, günlük seri ve rozet sistemiyle ilerler. Kullanıcılar oluşturulan yarışmalara katılabilir. Liderlik tablosu ve sıralama görüntülenir. Sosyal akışta gönderi paylaşılır, yorum yapılır ve kullanıcılar takip edilir. Engelleme ve bildirme akışı ile yönetici moderasyonu vardır. Kullanıcı onay verdikten sonra ARGENT AI portföyü, emirleri ve piyasayı açıklar; AI kullanıcının izniyle emir gönderip bakiye değiştirebilir.

**Platform:** Android uygulaması bildirimler (FCM), biyometrik kilit, ana ekran widget'ı, Türkçe/İngilizce arayüz, açık/koyu tema ve Google ile giriş sunar. Oluşturulan hesap uygulama içinden silinebilir. Compose Desktop terminali aynı gateway'e bağlanır. ARGENT Ktor tabanlı gateway, bağımsız eşleştirme motoru, ledger, risk ve piyasa modüllerinden oluşan çok modüllü bir Kotlin projesidir. Kalıcı veriler PostgreSQL'de, önbellek ve sayaçlar Redis'te, servis olayları RabbitMQ üzerinde tutulur. 

<div align="center">
  <img width="100%" alt="Image" src="https://github.com/user-attachments/assets/615df1f6-3d43-48b8-ae87-a7c201bc3c10" />
</div>

## Yayın durumu

ARGENT Android uygulaması **Google Play'de yayınlanmak üzere hazırlanmaktadır**. Yayın öncesinde sunucu altyapısı, gizlilik politikası ve kapalı test aşamaları tamamlanacaktır. Yayınlandığında mağaza bağlantısı bu bölüme eklenecektir.

## Mimari ve kullanılan teknolojiler

```mermaid
flowchart TB
    subgraph Clients[İstemciler]
        direction LR
        Desktop[Terminal]
        Android[Android]
    end

    subgraph Gateway[Gateway · Ktor]
        direction LR
        API[REST · WebSocket]
        Auth[Kimlik doğrulama]
        Assistant[ARGENT AI]
        Market[Piyasa verisi]
        Trading[Emir servisi]
    end

    subgraph Core[Eşleştirme ve muhasebe]
        direction LR
        Risk[Risk]
        Matching[Matching Core]
        Engine[Eşleştirme motoru]
        Ledger[Çift girişli ledger]
    end

    subgraph Providers[Veri sağlayıcıları]
        direction LR
        Binance[Binance · Kripto]
        News[Resmî RSS haberleri]
        Paper[Paper · BIST]
        Groq[Groq · LLM]
    end

    subgraph Runtime[Altyapı · Docker Compose]
        direction LR
        PostgreSQL[(PostgreSQL)]
        Redis[(Redis)]
        RabbitMQ[(RabbitMQ)]
        Metrics[Prometheus · Grafana]
    end

    Desktop --> API
    Android --> API
    API --> Auth
    API --> Assistant
    API --> Market
    API --> Trading
    Assistant --> Groq
    Trading --> Risk
    Risk --> Matching
    Matching --> Engine
    Matching --> Ledger
    Binance --> Market
    News --> Market
    Paper --> Market
    Auth --> PostgreSQL
    Trading --> PostgreSQL
    Ledger --> PostgreSQL
    Market --> Redis
    Matching --> RabbitMQ
    API --> Metrics
```

| Katman | Teknoloji | Kullanım amacı |
| --- | --- | --- |
| İstemciler | Kotlin, Compose Desktop, Jetpack Compose, Ktor Client | Masaüstü ve Android arayüzleri; REST ve WebSocket üzerinden gateway iletişimi |
| Gateway | Ktor, Kotlin Coroutines, kotlinx.serialization | HTTP API, WebSocket, JSON, kimlik doğrulama ve istemci isteklerinin yönlendirilmesi |
| Eşleştirme ve muhasebe | `argent-engine`, `argent-ledger`, `argent-matching-core` | Emir defteri/eşleştirme, çift girişli muhasebe ve yeniden kullanılabilir çekirdek API'si |
| Piyasa ve risk | `argent-market`, `argent-risk` | Piyasa akışlarını birleştirme, teknik göstergeler, alarm kontrolleri ve emir öncesi risk denetimleri |
| Kalıcılık ve mesajlaşma | PostgreSQL, Exposed, HikariCP, Redis, RabbitMQ | Kalıcı hesap/emir/ledger verileri, bağlantı havuzu, önbellek ve servis olaylarının iletimi |
| Sağlayıcılar | Binance public stream, CoinGecko snapshot fallback, resmî RSS, paper fiyat sağlayıcısı | Kripto kotasyonları; ABD ve BIST için açıkça etiketlenen simülasyon; resmî haber başlıkları |
| Gözlemlenebilirlik | Micrometer, Prometheus, Grafana | Gateway metriklerini toplama ve panolarda izleme |
| Paketleme ve otomasyon | Docker Compose, Gradle, GitHub Actions | Yerel servis ortamı, çok modüllü derleme ve test/derleme CI iş akışı |

**Emir akışı:** İstemci isteği Ktor Gateway'e gelir; risk kontrollerinden sonra ARGENT eşleştirme motoruna iletilir. Eşleşme ve bakiye kayıtları ledger'a yazılır, kalıcı olaylar PostgreSQL'de saklanır ve ilgili olaylar RabbitMQ üzerinden yayınlanır. Bu akış paper trading içindir; gerçek aracı kuruma emir iletmez.

**Veri akışı:** Kripto kotasyonları öncelikle Binance public akışından, akış kullanılamadığında CoinGecko herkese açık snapshot uç noktasından alınır. Ekranda kaynak ve güncelleme zamanı gösterilir. BIST ve ABD hisseleri varsayılan olarak paper simülasyonudur; kaynak etiketi görünür ve simüle fiyat emir/veri geçmişi üretmez. Haberler Federal Reserve, SEC, ECB ve TCMB'nin herkese açık RSS/Atom başlıklarından alınır; uygulama tam haber metni saklamaz. Türkçe başlık çevirileri sunucu tarafında isteğe bağlı Groq yapılandırmasıyla üretilir; çeviri yoksa özgün başlık gösterilir.

**AI ve güvenlik:** AI sohbeti, kullanıcı açık rıza verdikten sonra soruyu ve yanıt için gereken asgari hesap/emir/piyasa bağlamını yapılandırılmış sağlayıcıya (varsayılan Groq) gönderir; ad, e-posta, kullanıcı kimliği ve ham kimlik bilgileri gönderilmez. Kullanıcı başına 5 başlangıç sorusu ve UTC gününde 1 ücretsiz soru, PostgreSQL'de sunucu tarafında uygulanır. `ARGENT_AI_DAILY_TOKEN_BUDGET` toplam günlük tahmini token bütçesini sınırlar; Redis yalnızca kullanım sayacını izler. Kısa yanıt sınırı, kısa süreli yanıt önbelleği ve yapılandırılabilir `ARGENT_AI_BASE_URL`/`ARGENT_AI_MODEL` maliyeti azaltır. Rıza geri çekilebilir; kota veya sistem bütçesi bittiğinde gateway isteği reddeder. AI emri kendiliğinden göndermez; yalnızca taslak hazırlar, gönderim kullanıcı onayıyla olur.


## Öne çıkanlar

- Limit/piyasa emirleri, kısmi dolum, iptal ve emir geçmişi
- Olay tabanlı eşleştirme motoru ve çift girişli ledger
- Kripto kotasyonları için Binance public feed; BIST, fonlar, ABD hisseleri ve örnek opsiyon/VİOP kontratları için paper fiyat akışı
- Binance/CoinGecko kripto kotasyonları; BIST/ABD için yönetici tarafından kapatılabilen simüle fiyat akışı
- Resmî kaynaklardan haber başlığı, kaynak, yayın saati ve özgün bağlantı
- ARGENT AI ile portföy, emir ve piyasa açıklamaları; emir taslağını kullanıcı onayıyla gönderme
- Masaüstü ve Android istemcilerinde hesap/çalışma alanı yönetimi ve görünüm ayarları

## Piyasa verisi

Piyasa verisi varsayılan olarak tüm varlıklarda simüledir. Binance ve CoinGecko sağlayıcı kodları korunur; canlı kripto verisini açmak için `MARKET_DATA_MODE=BINANCE_PUBLIC` ve `MARKET_DATA_LICENSE_CONFIRMED=true` birlikte gerekir. Halka açık gösterim hakları doğrulanana kadar lisans bayrağını `false` tutun. BIST, ABD hisseleri, fonlar, opsiyonlar ve VİOP simüle edilir; simülasyon fiyatları gerçek piyasa verisi değildir.

BIST gerçek zamanlı verisi için borsa/veri sağlayıcısı yetkilendirmesi ve dağıtım koşulları geçerlidir. ABD veri sağlayıcılarının ücretsiz planları istek kotası ve kullanım lisansıyla sınırlıdır; bu sınırlar sağlayıcıya göre değişir.

## Başlatma

Gereksinimler: Docker Desktop, JDK 21 ve Android derlemesi için Android SDK/JDK.

```powershell
Copy-Item .env.example .env
# .env içinde JWT_SECRET ve ilk admin hesabını ayarla
.\scripts\start-stack.ps1
```

Masaüstü: `.\gradlew.bat :argent-terminal:run`

Android APK: `.\scripts\package-android.ps1`

Gateway yerel adresi `http://127.0.0.1:8080`; Android emülatörü `http://10.0.2.2:8080` kullanır.

Linux/macOS için Bash karşılıkları `start.sh` ve `scripts/*.sh` altında bulunur. Örneğin `./scripts/start.sh`, `./scripts/start-terminal.sh`, `./scripts/package-android.sh` ve `./scripts/verify.sh` kullanılabilir. PostgreSQL entegrasyon, backup/restore ve yerel health kontrolü için sırasıyla `scripts/test-postgres-integration.sh`, `scripts/verify-db-backup-restore.sh` ve `scripts/verify-local-release.sh` vardır. Yerel PostgreSQL işlemleri Docker Compose gerektirir.

Ücretsiz bulut VM üzerinde Gateway dağıtımı için [ücretsiz altyapı kılavuzuna](docs/free-gateway-deployment.md) bakın. Prometheus ve Grafana varsayılan Compose başlatmasına dahil değildir; gerektiğinde `--profile observability` ile ayrıca açılır.

Herkese açık kayıt güvenlik nedeniyle varsayılan olarak kapalıdır. Kayıt açmak istediğiniz ortamda `PUBLIC_SIGNUP_ENABLED=true` ayarlayın; kullanıcılar e-posta/şifre üzerinden TRADER hesabı oluşturabilir. Yeni hesaplara bir kez 25.000 USDT ve 500.000 TRY sanal nakit verilir; gerçek para veya çekim yoktur. Google girişi için Google Cloud OAuth istemci kimliklerini `.env` içindeki `GOOGLE_WEB_CLIENT_ID` (Android) ve `GOOGLE_DESKTOP_CLIENT_ID` (masaüstü) alanlarına girin. Admin davet akışı ayrıca korunur. Dış dağıtımda `ARGENT_PUBLISH_HOST=127.0.0.1` değerini koruyun ve HTTPS ters vekilini sunucu üzerinde gateway'e bağlayın; veritabanı ve mesajlaşma portlarını internete açmayın.

## Terminal profesyonel araçları

- **Komut satırı** (`Ctrl/⌘ + K`): `al 10 BTCUSDT @ 65000`, `sat 50% mkt`, `sat 5 stop 240 limit 238`, `kapat THYAO`, `kapat hepsi`, `iptal hepsi`, `alarm BTCUSDT üst 70000`, `risk 1% stop 64000 hedef 70000`, `tf 5m`, `mum`, `export emirler`. Emir komutları yalnızca bileti doldurur; gönderim emir düğmesiyle yapılır.
- **Pozisyonlar** (`Ctrl/⌘ + 6`): anlık açık K/Z, yüzde, ağırlık, tek tıkla kapatma, tümünü kapatma ve tüm emirleri iptal.
- **Time & Sales** (`Ctrl/⌘ + 7`): alıcı/satıcı yönü, delta, VWAP, işlem/dk ve büyük işlem vurgusu.
- **Risk hesaplayıcı**: bilet üzerindeki `Risk` düğmesi; özkaynak yüzdesi ve stop mesafesinden lot hesaplar, risk/ödül gösterir.
- **Emir onayı ve koruma**: gönderimden önce özet, fiyat sapması, stop tetik, büyük emir ve defter kayması uyarıları. `onay kapat`, `koruma sapma 5`, `koruma boyut 25`, `koruma kayma 1`.
- **Mum grafik**: 15sn/1dk/5dk/15dk/1sa zaman dilimleri, Heikin-Ashi ve göstergeler.
- **Bildirimler**: emir dolumu/ret ve fiyat alarmı için masaüstü bildirimi (`bildirim aç|kapat`).
- **CSV dışa aktarım**: emirler, işlemler ve pozisyonlar `~/ARGENT/exports` altına yazılır.

## Terminal kısayolları

Masaüstü terminalinde `F1` (veya `Ctrl/⌘ + /`) kısayol listesini açar. Emirler klavyeden gönderilmez; her emir emir bileti düğmesiyle onaylanır.

| Kısayol | İşlev |
| --- | --- |
| `Ctrl/⌘ + 1…5` | Alt panel sekmeleri (Portföy, Açık emirler, İşlemlerim, Piyasa işleri, ARGENT AI) |
| `Ctrl/⌘ + B` / `Ctrl/⌘ + Shift + S` | Alış / satış yönünü seç |
| `Alt + ↓` / `Alt + ↑` | Sonraki / önceki enstrüman |
| `Ctrl/⌘ + ,` | Ayarlar |
| `Esc` | Yardımı veya Keşfet panelini kapat |

Grafikte EMA, SMA 20/50, Bollinger, VWAP, MACD ve RSI 14 göstergeleri açılıp kapatılabilir. Terminal kurulum dosyaları (`.msi`, `.dmg`, `.deb`) GitHub Actions'taki **Terminal release** iş akışıyla üretilir; dosyalar henüz kod imzalı değildir, bu yüzden Windows SmartScreen ve macOS Gatekeeper ilk açılışta uyarı gösterir. Terminal testleri `./gradlew :argent-terminal:test` ile çalışır.

## Eşleştirme + ledger çekirdeği

Çekirdek `argent-matching-core` modülünde yeniden kullanılabilir kütüphane olarak sunulur. PostgreSQL `DataSource` ve kalıcı olay sink'i vererek `ArgentMatchingCore` oluşturun; servis `ledger` ve `matchingEngine` sağlar. Gradle modül yayını:

```powershell
.\gradlew.bat :argent-common:publishToMavenLocal :argent-engine:publishToMavenLocal :argent-ledger:publishToMavenLocal :argent-matching-core:publishToMavenLocal
```

API yüzeyi ve bağımlılık koordinatları `argent-matching-core` Gradle modülünde tanımlıdır. HTTP API uygulamanın Gateway modülünde çalışır.

## Ayarlar ve gizli bilgiler

Terminal ve Android Ayarlar bölümünde hesap özeti, açık/koyu tema, metin boyutu ve yenileme aralığı bulunur. Örnek değişkenler `.env.example` içindedir.

## Lisans

Telif Hakkı (c) 2026 Nuran Ferhan Kasap. Tüm hakları saklıdır.

Yazılı izin olmadan bu kodun kullanılmasına, kopyalanmasına, değiştirilmesine veya dağıtılmasına izin verilmez.

Üçüncü taraf bileşenler kendi lisanslarına tabidir.


