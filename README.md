# Benim Gazetem

Yapay zekâ, LLM ya da ücretli API kullanmayan kişisel dijital gazete. Android'de çalışır, Kobo Sage için PDF üretir.

## Nasıl çalışır?

- Haber, köşe yazısı, makale, gündem ve etkinlik kaynakları **RSS/Atom** ya da **HTML sayfa** olarak tanımlanır. Bütün kaynaklar uygulamadan eklenip düzenlenebilir ve silinebilir.
- Her istekten önce **robots.txt** denetlenir. 401, 403, 429 ya da ödeme duvarı gibi engeller aşılmaz; bunlar kaynak raporuna yazılır. Uygulama içerik uydurmaz.
- Metin çıkarma klasik yöntemle yapılır. Sayfada paragraf yoğunluğu en yüksek blok bulunur; menü, paylaşım düğmeleri ve reklam blokları atılır.
- **Makaleler:** Vikipedi maddeleri (CC BY-SA 4.0) atıfla ve tam metin olarak verilir. Diğer yayıncılardan yalnızca kısa bir alıntı ve kaynak bağlantısı konur.
- **SQLite:** Basılan her haber, köşe yazısı ve makale kaydedilir. Bu sayede aynı içerik bir daha gelmez; akşam eki sabahı tekrar etmez. Başlığı çok benzeyen haberler de elenir.
- **Zamanlama:** Baskılar Türkiye saatiyle 06.00 ve 19.00'da otomatik üretilir (tam saatli alarm ve WorkManager ile). Akşam eki gece yarısından sonra üretilirse önceki günün haberlerini getirir.
- **PDF:** 3:4 dikey sayfa (360×480 pt), tek sütun, siyah-beyaz, DejaVu yazı tipleri (Türkçe karakter desteğiyle). İçindekiler, yer imleri, sayfa numaraları ve tıklanabilir kaynak bağlantıları var. İstenirse haberler, köşe yazıları ve makaleler ayrı PDF olarak da üretilir.
- **Kayıt yeri:** Dosyalar telefonda `İndirilenler/Benim Gazetem` klasörüne kaydedilir. Drive bağlıysa seçilen klasöre de yüklenir.

## Google Drive kurulumu (bir kez, ücretsiz)

1. https://console.cloud.google.com adresine gidip yeni bir proje aç.
2. **APIs & Services › Library** bölümünden **Google Drive API**'yi etkinleştir.
3. **OAuth consent screen** ayarlarında: User type **External** seç, durumu **Testing** olarak bırak, **Test users** listesine kendi Gmail adresini ekle.
4. **Credentials › Create credentials › OAuth client ID** yolunu izle, tür olarak **Android** seç:
   - Package name: `tr.emre.gazetem`
   - SHA-1: `FC:71:00:A5:23:85:91:6D:63:F3:5C:53:D2:F1:15:67:40:F6:E5:CD`
5. Uygulamada **Ayarlar › Drive'a bağlan** düğmesine bas, izni onayla ve **Her baskıyı Drive'a yükle** seçeneğini aç.

## Derleme

Her `main` push'unda GitHub Actions şunları yapar:

1. İmzalı APK'yı derler.
2. Bütün varsayılan kaynakları gerçekten çekerek test eder.
3. Örnek bir sabah baskısı PDF'i üretir.
4. Sonuçları **Releases** sayfasına koyar: APK, PDF'ler ve `kaynak-raporu.md`.

Kayıt dosyaları `ci-logs` dalına yazılır.

- `core/`: Saf Kotlin kodu: RSS/Atom ve HTML ayrıştırma, robots.txt, seçim kuralları, egzersizler.
- `shared-pdf/`: PDF dizgisi. Android'de pdfbox-android, CI'da Apache PDFBox ile çalışır.
- `app/`: Android uygulaması (Compose arayüzü, SQLite, zamanlama, Drive).
- `pdfcheck/`: CI'daki kaynak testi ve örnek PDF üretimi.

İmza anahtarı repoda tutulmaz. Kalıcı anahtar, GitHub Secrets'taki `KEYSTORE_B64` ve `KEYSTORE_PASSWORD` değerlerinden okunur. Bu sırlar yoksa her derleme geçici bir anahtarla imzalanır.
