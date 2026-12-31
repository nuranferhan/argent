# Güvenlik değişiklikleri

Kaynaklar: OWASP Mobile Application Security ve Web Service Security Cheat Sheet, OWASP Top 10:2025.
Android ve terminal ekranlarının tasarımı ve akışı değişmedi.

## Kapatılan açıklar

| Sorun | Çözüm | OWASP |
| --- | --- | --- |
| Portföy WebSocket'i çıkarılan üyeye veya süresi dolan token'a veri göndermeye devam ediyordu | Oturum 30 saniyede bir yeniden doğrulanıyor | A01 |
| `//api/v1/auth/login` veya `%6C` kodlamasıyla giriş hız sınırı atlanabiliyordu | Yol normalleştiriliyor | A07 |
| Hesap silme HTML formu ve parola sıfırlama sıkı hız sınırına tabi değildi | Ayrı sınırlar eklendi | A06, A07 |
| İstek gövdesi ve WebSocket mesajı için boyut sınırı yoktu | 256 KB (BIST CSV 5 MB), WebSocket 64 KB | Web Service: Message size |
| Güvenlik başlıkları yoktu | CSP, HSTS (prod), nosniff, DENY, no-referrer, no-store | A02 |
| SMTP sunucu adı doğrulanmıyordu (araya girme riski) | `checkserveridentity` açıldı | A04 |
| Giriş hataları hesabın durumunu ele veriyordu | Tek tip "Invalid credentials" | A07 |
| E-postası doğrulanmamış hesabı önceden açan kişi, Google ile girişten sonra da erişebiliyordu | Eski parola ve oturumlar iptal ediliyor | A07 |
| E-posta alanı virgül gibi ayraçlar kabul ediyordu | Sıkı biçim kontrolü | A05 |
| Bozuk JSON 500 hatası veriyordu | 400 dönüyor | A10 |
| Terminal/istemci internetteki bir adrese HTTP ile parola gönderebiliyordu | HTTP yalnızca yerel ağda serbest | A04 |
| `docker run` geliştirme ayarlarıyla açılıyordu | Dockerfile varsayılanı `prod` | A02 |
| Gateway konteyneri gereksiz yetkilerle çalışıyordu | Salt okunur, yetkisiz, süreç sınırı | A02 |

## Android sertleştirme (yalnızca release)

- Root, hata ayıklayıcı, Frida/Xposed veya (ayarlanırsa) farklı imza algılanırsa oturum silinir ve uygulama kapanır.
- Ekran görüntüsü ve son uygulamalar önizlemesi engellenir; üstüne çizim yapan uygulamadan gelen dokunuşlar yok sayılır.
- R8 ile kod karıştırma güçlendirildi, v/d/i logları çıkarılıyor.
- Yalnızca HTTPS ve sistem sertifikaları; yedekleme ve cihazdan cihaza aktarım kapalı.
- WebView başka sayfaya gidemez; parola alanı parola klavyesi kullanır.

## Derleme ayarları

- `ARGENT_SIGNER_SHA256`: release imza sertifikasının SHA-256 değeri (`apksigner verify --print-certs app.apk`).
  Play App Signing kullanılıyorsa Play Console'daki "app signing key" değeri girilmeli.
- `-PARGENT_ALLOW_SCREENSHOTS=true`: yalnızca demo videosu çekerken.


