# Piyasa verileri ve Binance Spot Testnet

ARGENT piyasa verisi ile emir yürütmeyi ayrı tutar. Harici sağlayıcı erişimleri yalnızca gateway sunucusundan yapılır; mobil ve masaüstü istemciler normalize edilmiş ARGENT API yanıtlarını alır.

## Kripto kotasyonları

Varsayılan mod `MARKET_DATA_MODE=SIMULATED` ayarıyla bütün varlıklar için ARGENT'in paper fiyatlarını kullanır. Binance ve CoinGecko sağlayıcı kodları korunmuştur; canlı veri ancak `MARKET_DATA_MODE=BINANCE_PUBLIC` ve `MARKET_DATA_LICENSE_CONFIRMED=true` birlikte ayarlandığında açılır. Lisans/halka açık gösterim hakları teyit edilene kadar bu onay `false` kalmalıdır. BINANCE_PUBLIC modunda Binance akışı ve CoinGecko fallback'i devreye girer; kotasyonlarda kaynak ve zaman belirtilir.

Binance public verisini ürün içinde göstermeden önce Binance kullanım koşullarını, kaynak atfı ve yeniden dağıtım/lisans gerekliliklerini doğrulayın. Bu depodaki entegrasyon emir göndermez; Binance Spot Testnet emirleri ayrı bir özelliktir.

## BIST ve ABD hisseleri

BIST hisseleri, fonlar, opsiyonlar ve VİOP ile ABD hisseleri varsayılan olarak ARGENT tarafından üretilen paper simülasyon fiyatlarını kullanır. `BIST_SIMULATION_ENABLED` ve `US_SIMULATION_ENABLED` varsayılan olarak `true` değerindedir; yalnızca yönetici API'siyle kapatılabilir. Simüle fiyatlar emir defteri, mum geçmişi, işlem geçmişi veya hacim verisi olarak sunulmaz. Fiyat kartları kaynak türünü açıkça belirtir.

Simülasyon başlangıç akışı `MARKET_SIMULATION_SEED` ile tekrarlanabilir; varsayılan değer `10645015`'tir. Bu ayar gerçek piyasa verisi üretmez. Simülasyon anahtarını değiştirdikten sonra gateway'i yeniden başlatın.

## Haberler ve Türkçe başlıklar

Haber akışı Federal Reserve, SEC, ECB ve TCMB'nin izin listesine alınmış resmî RSS/Atom uç noktalarından yalnızca başlık, kaynak, yayın zamanı ve özgün bağlantıyı alır. Tam haber gövdesi saklanmaz; haber görselleri istemciye indirilmez. Her iki arayüz dilinde sunucu, Groq uyumlu AI anahtarı yapılandırılmışsa başlığın dilini algılar ve gerekirse hedef dile çevirir (Türkçe arayüzde İngilizce, İngilizce arayüzde Türkçe başlıklar); çeviriyi makale bağlantısına göre çalışma süresince önbelleğe alır. Üçüncü taraf çeviri yedeği (MyMemory) kaldırılmıştır: AI anahtarı yoksa ya da çağrı başarısız olursa özgün başlık gösterilir. İstemci, çeviri hazır olana kadar kısa aralıklarla yeniden sorar.

## Grafik geçmişi ve simülasyon ayrımı

Yalnızca simüle olmayan kotasyonlar mum deposuna ve teknik analiz geçmişine girer. Simüle BIST/ABD fiyatlarından geçmiş mum, hacim veya işlem üretimi yapılmaz. Kalıcı mumlar Flyway `V2__market_candles.sql` migration'ıyla kurulan `market_candles` tablosunda saklanır; API `1m`, `5m`, `15m`, `60m` ve `1d` aralıklarını sunar.

## Kaynak kullanımı ve haklar

Binance ve CoinGecko verileri public endpoint'lerden sunulur; public erişim, ticari gösterim ya da yeniden dağıtım lisansı verildiği anlamına gelmez. Hedef deployment ve kullanıcı gösterimi için sağlayıcı şartlarını/izinlerini dağıtımdan önce doğrulayın. BIST/ABD simülasyonları lisanslı borsa kotasyonu değildir. ARGENT'in normal emirleri dahili eşleştirme motoruna gider.

## Binance Spot Testnet

Binance Spot Testnet için özel kimlik bilgileri oluştururken Binance'in [resmî Spot Testnet şartlarını ve dokümantasyonunu](https://developers.binance.com/en/docs/products/spot/testnet/TESTNET-TERMS-OF-USE) izleyin. Production key kullanmayın. Her iki değeri de repository kökündeki yok sayılan yerel `.env` dosyasında tutun:

```dotenv
BINANCE_SPOT_TESTNET_API_KEY=your_testnet_key
BINANCE_SPOT_TESTNET_SECRET=your_testnet_secret
```

`.env` dosyasını commit etmeyin, kimlik bilgilerini sohbete yapıştırmayın ve hiçbir API key için withdrawals özelliğini açmayın. Değerleri ekledikten sonra yerel gateway'i yeniden başlatın/derleyin:

```powershell
docker compose --profile app up -d --build gateway
```

Gateway sağlıklı duruma geldikten sonra masaüstü uygulamasında global `ADMIN` hesabıyla oturum açıp **Çalışma alanı** bölümünü açın. Spot Testnet paneli kimlik bilgilerinin ayarlı olup olmadığını gösterir. LIMIT (GTC/IOC/FOK) ve MARKET emirleri, durum sorgulama ve iptal işlemleri yalnızca `https://testnet.binance.vision` adresine gider.

Yeni bir Testnet emri gönderildiğinde ARGENT, client/order eşlemesini yerel olarak kaydeder ve isteği göndermeden önce gerekli simüle varlığı rezerve eder. Her fill yalnızca bir kez ARGENT ledger'ına işlenir; bunun için Binance'in emir başına trade execution kayıtları alınır. Base/quote commission ve ilgili varlıkta yeterli simüle bakiye varsa üçüncü varlık commission'ları da hesaba katılır. Partial fill durumunda bakiyeler güncellenirken açık emir miktarı rezerve kalır. İptal veya terminal durumdaki tamamlanma, kullanılmayan rezervi serbest bırakır. Gateway çalışırken background poller aktif emirlerin durumunu eşitler ve restart sonrasında izlenen aktif emirleri yeniden takibe alır. Fill geçmişi eksikse veya commission yerel olarak settlement edilemiyorsa güvenlik amacıyla emir `SETTLEMENT_REVIEW` durumuna alınır ve bakiye blokesi korunur.

ARGENT'in başlangıçta verdiği geliştirme bakiyeleri **Binance Testnet'ten alınmaz**; bu nedenle Testnet cüzdanının başlangıç bakiyesiyle aynı olmayabilir. İşlemlerden sonra ARGENT, fill farklarını ve commission'ları kendi simüle bakiyelerine yansıtır. Binance ise Testnet cüzdanındaki fonları ayrıca kontrol eder. Testnet bakiyeleri ve gerçek emirler Binance sandbox'ında kalır; gerçek para kullanılmaz.

Gateway tek bir yerel Testnet key pair kullanır; bu nedenle erişim yalnızca ADMIN rolüne açıktır. Bu özellik paylaşılan/public deployment için değil, yerel geliştirme içindir. Key ve secret environment variable'lardan okunur; status endpoint'inden döndürülmez ve bilerek log'lara yazılmaz. Testnet host'u kod içinde sabittir; production endpoint yapılandırması yoktur.

Admin API:

- `GET /api/v1/admin/binance-spot-testnet` — iki kimlik bilgisinin ayarlı olup olmadığını bildirir.
- `POST /api/v1/admin/binance-spot-testnet/orders` — JSON: `{"symbol":"BTCUSDT","side":"BUY","type":"LIMIT","quantity":"0.001","price":"30000","timeInForce":"GTC","clientOrderId":"argent-demo-1"}`. `type`, `LIMIT` veya `MARKET`; LIMIT için `timeInForce`, `GTC`, `IOC` veya `FOK) olabilir.
- `GET /api/v1/admin/binance-spot-testnet/orders/{orderId}?symbol=BTCUSDT` — emir durumunu sorgular.
- `DELETE /api/v1/admin/binance-spot-testnet/orders/{orderId}?symbol=BTCUSDT` — emri iptal eder.

Tüm endpoint'ler ARGENT admin Bearer token'ı gerektirir. Exchange tarafından reddedilen emirler (örneğin geçersiz symbol filter veya yetersiz Testnet bakiyesi) hata olarak bildirilir; adapter emri sessizce dahili matching'e yönlendirmez.

## BIST geçmiş verisi replay'i

Canlı BIST geçmiş verisi replay'i isteğe bağlıdır; varsayılan BIST paper-price simulator bundan bağımsız çalışır. Replay API, yerel admin'in sağladığı CSV dosyasını kabul eder. ARGENT BIST verisini indirmez, yeniden dağıtmaz veya bu verinin kullanım hakkını sağlamaz. Dosyaları içe aktarmadan ya da paylaşmadan önce veri sağlayıcısının şartlarını kontrol edin. Lisanslı veri setlerini veya özel verileri GitHub'a eklemeyin.

Kabul edilen CSV sütunları ve sıraları:

```csv
timestamp,symbol,price,volume24h
2026-01-02T10:00:00Z,THYAO,300.25,1000
2026-01-02T10:01:00Z,THYAO,300.50,1250
```

`volume24h` isteğe bağlıdır. Timestamp değerleri Unix milliseconds veya ISO-8601 olabilir; satırlar zaman sırasına göre olmalıdır. Semboller yapılandırılmış equity enstrümanlarından biri olmalıdır (`THYAO`, `GARAN`, `ASELS`, `EREGL`, `SISE`). Limitler: 50.000 satır ve 2 MiB. `speed` değeri timestamp aralıklarını böler; varsayılan `1000`, bir dakikayı yaklaşık 60 ms'ye sıkıştırır. Uzun aralıklar beş saniyeyle sınırlandırılır. Replay sırasında equity simulator duraklar; crypto simülasyonu/public data akışı devam eder.

ARGENT admin token'ı aldıktan sonra PowerShell ile yerel CSV'yi gönderebilirsiniz:

```powershell
$csv = Get-Content .\bist-history.csv -Raw
$payload = @{ csv = $csv; speed = 1000 } | ConvertTo-Json -Compress
Invoke-RestMethod http://127.0.0.1:8080/api/v1/admin/market-data/bist/replay `
  -Method Post -Headers @{ Authorization = "Bearer $token" } `
  -ContentType "application/json" -Body $payload

Invoke-RestMethod http://127.0.0.1:8080/api/v1/admin/market-data/bist/replay `
  -Headers @{ Authorization = "Bearer $token" }
```

Yanıt replay ID'si, state, satır sayısı ve işlenen satır sayısını içerir. Ticker güncellemeleri normal ticker stream'ine `bist-csv-replay` kaynağıyla gönderilir. Bu, geçmiş verinin oynatılmasıdır; lisanslı canlı BIST feed'i veya BIST işlem yeri değildir.

Binance Spot Testnet imzalı istekleri, yerel saat sapmasına tolerans göstermek için sabit Testnet server-time endpoint'iyle timestamp eşlemesi yapar. Kimlik bilgileri gateway üzerinde kalır ve desktop client'a gönderilmez.

## Dış kaynak kayıtları (Faz 0.5)

SIMULATED modda gateway'den dışarı yalnızca aşağıdaki "açık" kaynaklara çıkış olur. "Kapalı" satırlar kodda durur ama çağrılmaz.

| Kaynak | Adres | Kullanım | Atıf / koşul | Durum | Kapatma yolu |
| --- | --- | --- | --- | --- | --- |
| Frankfurter | api.frankfurter.dev | Günlük USD/TRY referans kuru (yalnızca gösterim/çevrim) | Lisanslar ekranında anılır | Açık | Kur çevrimi yoksa USD'ye düşer; kodda endpoint parametresi |
| Federal Reserve RSS | federalreserve.gov/feeds/press_all.xml | Başlık, kaynak, zaman, özgün bağlantı | Yayıncıya aittir; tam metin saklanmaz | Açık | `OFFICIAL_FEEDS` listesinden çıkar |
| U.S. SEC RSS | sec.gov/news/pressreleases.rss | Aynı | Aynı | Açık | Aynı |
| ECB RSS | ecb.europa.eu/rss/press.html | Aynı | Aynı | Açık | Aynı |
| TCMB RSS | tcmb.gov.tr (RSS) | Aynı | Aynı | Açık | Aynı |
| AI sağlayıcı (varsayılan Groq) | api.groq.com/openai/v1 | Asistan ve haber çevirisi | Gizlilik politikasında ve rıza metninde belirtilir; ad/e-posta/kimlik gönderilmez | Açık (anahtar varsa) | `ARGENT_AI_API_KEY` boş bırakılır |
| Binance public | api.binance.com | Canlı kripto kotasyonu, USDT/TRY | Kullanım koşulları doğrulanmadı | Kapalı | `MARKET_DATA_MODE=SIMULATED` (varsayılan) |
| CoinGecko | api.coingecko.com | Kripto referans verisi | Ücretsiz plan atıf ister; ticari lisans yok | Kapalı | Aynı |
| MyMemory | api.mymemory.translated.net | Eski çeviri yedeği | — | Kaldırıldı | — |

Binance çağrısı (USDT/TRY dahil) yalnızca `MARKET_DATA_MODE=BINANCE_PUBLIC` ve `MARKET_DATA_LICENSE_CONFIRMED=true` birlikte ayarlıysa yapılır.
