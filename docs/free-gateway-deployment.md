# Ücretsiz altyapıda ARGENT Gateway

Bu kurulum, ücretli VPS satın almadan erken kullanıcı testi için Gateway'i Oracle Cloud Infrastructure Always Free VM üzerinde çalıştırmayı hedefler. Gateway, PostgreSQL, Redis ve RabbitMQ aynı ARM VM'de Docker Compose ile çalışır. Piyasa fiyatları simüle kalır; bu kurulum piyasa verisi lisansı veya Groq kotası sağlamaz.

## Ücretsiz kaynak sınırı

Oracle'ın güncel Always Free A1 kotası ayda toplam 1.500 OCPU-saat ve 9.000 GB-saat, yani sürekli çalışan tek VM için en çok 2 OCPU ve 12 GB RAM'dir. 50 GB başlangıç diski ücretsiz blok depolama kotasına dahildir. Kaynak oluştururken Console'da **Always Free Eligible** etiketini doğrulayın; trial kredisiyle ücretli kaynak açmayın. A1 kapasitesi bölgede bulunmayabilir. Oracle, A1 VM'yi 7 günlük dönemde CPU, ağ ve RAM kullanımının yüzde 20'nin altında kalması durumunda boşta sayıp geri alabilir. Bu yüzden bu kurulum ücret çıkarmadan prototip/erken kullanım sağlayabilir; kesintisiz hizmet garantisi vermez.

Oracle kayıt sırasında telefon ve kart doğrulaması isteyebilir. Bu tek başına ücret alındığı anlamına gelmez; yalnızca Always Free etiketli kaynakları kullanın, ücretli hesaba yükseltmeyin ve kullanım panelini izleyin. Özel alan adı ücretli olabilir. Alan adınız yoksa ücretsiz DNS alt alan adı kullanılabilir; kullanılabilirlik ve koşullar sağlayıcıya bağlıdır.

## Kurulum sırası

1. OCI Free Tier hesabı açın ve ana bölgeyi seçin. Trial kredisiyle ücretli kaynak oluşturmayın.
2. Ubuntu ARM imajı ile `VM.Standard.A1.Flex`, 2 OCPU, 12 GB RAM ve 50 GB boot volume VM oluşturun. Kaynak kartındaki **Always Free Eligible** etiketini doğrulayın.
3. VCN güvenlik kurallarında SSH `22` portunu yalnızca kendi IP adresinize; HTTP `80` ve HTTPS `443` portlarını herkese açın. `8080`, `5432`, `6379`, `5672` ve `15672` portlarını internete açmayın.
4. DNS A kaydını VM'nin genel IPv4 adresine yönlendirin. DNS adı VM'ye yönelmeden TLS sertifikası alınamaz.
5. VM'ye [Docker'ın resmi Ubuntu kurulumundaki](https://docs.docker.com/engine/install/ubuntu/) Docker Engine ve Compose eklentisini kurun. Caddy'yi VM üzerinde servis olarak kurun; [Caddy'nin resmi Ubuntu/Debian paket adımlarını](https://caddyserver.com/docs/install) izleyin.
6. Repoyu VM'ye alın ve `.env` oluşturun:

   ```sh
   git clone https://github.com/nuranferhan/argent.git
   cd argent
   cp .env.example .env
   chmod 600 .env
   ```

7. `.env` dosyasında aşağıdaki üretim ayarlarını yapın. Her gizli alan için `openssl rand -hex 32` komutunu ayrı çalıştırın; örnek/geliştirme parolalarını kullanmayın. Üretilen değerleri Git'e eklemeyin.

   ```dotenv
   ARGENT_ENV=prod
   ARGENT_PUBLISH_HOST=127.0.0.1
   ARGENT_CORS_HOSTS=api.ornek-alan-adiniz
   POSTGRES_PASSWORD=<postgres-icin-ayri-hex-gizli-deger>
   REDIS_PASSWORD=<redis-icin-ayri-hex-gizli-deger>
   RABBITMQ_PASSWORD=<rabbitmq-icin-ayri-hex-gizli-deger>
   JWT_SECRET=<jwt-icin-ayri-hex-gizli-deger>
   GRAFANA_ADMIN_PASSWORD=<grafana-icin-ayri-hex-gizli-deger>
   OBSERVABILITY_TOKEN=<gozlemlenebilirlik-icin-ayri-hex-gizli-deger>
   MARKET_DATA_MODE=SIMULATED
   MARKET_DATA_LICENSE_CONFIRMED=false
   BIST_SIMULATION_ENABLED=true
   US_SIMULATION_ENABLED=true
   SEED_MARKET_MAKER=false
   SEED_DEMO_FUNDS=false
   PUBLIC_SIGNUP_ENABLED=false
   ```

   Compose, DB/Redis/RabbitMQ bağlantı parolalarını bu üç parola alanından kendisi oluşturur. `ARGENT_CORS_HOSTS` alanına `https://` veya yol olmadan uygulama web alan adının host kısmını yazın. Yalnızca native istemciler olsa bile üretim yapılandırması açık CORS listesi bekliyor. İlk admin hesabı oluşturmak için `BOOTSTRAP_ADMIN_EMAIL` ve `BOOTSTRAP_ADMIN_PASSWORD` değerlerini birlikte ayarlayın. Google girişi kullanacaksanız Web istemci kimliğini ekleyin; Google istemci kimlikleri sır değildir.

8. Caddy yapılandırmasına kendi DNS adınızı yazın:

   ```caddyfile
   api.ornek-alan-adiniz {
       reverse_proxy 127.0.0.1:8080
   }
   ```

   Caddy, 80/443 üzerinden HTTPS sertifikasını otomatik yönetir. Güvenlik duvarında bu iki port erişilebilir olmalıdır.

9. Gateway imajını VM üzerinde derleyip başlatın:

   ```sh
   docker compose --profile app up -d --build gateway
   docker compose ps
   ```

   Prometheus/Grafana gerektiğinde ayrıca `--profile observability` ile açılır. Bu servisler küçük VM'de RAM tüketir; ücretsiz başlangıç kurulumunda kapalı bırakın.

10. Uygulama istemcilerindeki Gateway adresini `https://api.ornek-alan-adiniz` yapın. İç ağ health kontrolü için token'ı shell'e yükleyip isteği gönderin:

   ```sh
   set -a
   . ./.env
   set +a
   curl -fsS -H "Authorization: Bearer $OBSERVABILITY_TOKEN" http://127.0.0.1:8080/health
   ```

   `.env` içeriğini veya token'ı herkese açık terminal çıktısına, ekran görüntüsüne ya da Git'e koymayın.

## Veri koruma ve maliyet sınırı

- PostgreSQL `pgdata` named volume içinde kalıcıdır; VM/disk arızasına karşı yedek değildir. Düzenli `pg_dump` alıp Always Free Object Storage kotası içinde ayrı saklayın ve geri yüklemeyi deneyin.
- Oracle'ın ücretsiz dışarı veri aktarım kotası 10 TB/aydır. Kullanım panelini izleyin; ücretli kaynak veya ücretli hesap yükseltmesi yapmayın.
- Groq, Google OAuth, DNS ve harici haber servisleri VM kotasından ayrıdır. Groq ücretsiz kotası ve sağlayıcı koşulları değişebilir. AI anahtarı eklenmezse AI yanıtları kullanılabilir olmayabilir; API anahtarını istemci uygulamasına koymayın.
- Always Free kaynakları kapasite ve boşta kalma koşullarına bağlıdır. Bu kurulum küçük ölçekli deneme içindir; SLA, yüksek erişilebilirlik, otomatik yedekleme veya ücretli VPS eşdeğeri garanti etmez. Kullanıcı sayısı ve hizmet önemi arttığında ücretli barındırma ya da sürekli açık kendi donanımınız gerekir.

## Ücretsiz HTTPS adresi ve ağ kuralları (Faz 6.2 – 6.3)

1. **Alt alan adı:** DuckDNS'te (duckdns.org) ücretsiz bir ad alın ve A kaydını VM'nin genel IPv4 adresine yönlendirin. Hizmet koşullarını ve Let's Encrypt sertifika oran sınırlarını kontrol edin; sertifika, DNS kaydı VM'ye yönelmeden alınamaz.
2. **Caddy:** Yukarıdaki 8. adımdaki Caddy yapılandırmasında adı kendi alt alan adınızla değiştirin, sonra `sudo systemctl reload caddy` çalıştırın. Sertifika 80/443 üzerinden otomatik alınır ve yenilenir.
3. **Güvenlik duvarı:** Oracle VCN kurallarında yalnızca 80 ve 443 herkese, 22 yalnızca kendi IP adresinize açık olmalı. Ubuntu imajında ayrıca VM içindeki `iptables` kurallarında 80/443'ü açmanız gerekebilir. 8080, 5432, 6379, 5672 ve 15672 kapalı kalır; compose bu portları zaten `127.0.0.1`'e bağlar.
4. **Doğrulama:** Telefonun mobil verisinde `https://<alt-alan-adi>/health` açıldığında TLS hatası olmamalı (token yoksa 401 beklenir).
5. **`.env`:** Mevcut `.env` dosyanıza şu satırları ekleyin (başka dosya gerekmez): `ARGENT_SYNTHETIC_LIQUIDITY=true`, `SEED_MARKET_MAKER=true`, `SEED_DEMO_FUNDS=false` ve en az 16 karakterlik bir `MARKET_MAKER_PASSWORD`. Bu satırlarla piyasa yapıcı üretimde de başlar; yeni hesaplar başlangıç bakiyesini kayıt sırasında zaten alır. Bu ayar olmadan üretimde emirleri karşılayacak likidite yoktur. SMTP, `PUBLIC_BASE_URL` ve `ARGENT_CONTACT_EMAIL` değerleri de `.env`'e girilir (şablon `.env.example`'dadır).
6. **Android:** Release derlemede adres derleme zamanında verilir: `./gradlew :argent-android:bundleRelease -PARGENT_GATEWAY_URL=https://<alt-alan-adi>`. Adres `https://` ile başlamıyorsa derleme durur; debug derleme emülatör adresini (`10.0.2.2:8080`) kullanır ve "Gateway URL" alanı yalnızca debug'da görünür.
7. **Kayıt "çalışmıyor" teşhisi:** `docker compose exec gateway env | grep -E "SIGNUP|SMTP|PUBLIC_BASE"` ile değişkenlerin konteynıra ulaştığını doğrulayın. SMTP boşsa hesaplar e-posta doğrulaması olmadan "doğrulanmış" sayılır; Brevo SMTP bilgilerini girin.
