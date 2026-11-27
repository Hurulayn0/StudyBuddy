# StudyBuddy – iki telefonla bilgisayarda sunum

Bu bilgisayarda iki ayrı Android 14 deneme cihazı oluşturuldu: StudyBuddyTeacherDemo (emulator-5556) ve StudyBuddyStudentDemo (emulator-5558). Önceki Pixel_3 / Pixel_5 cihazlarının hesapları ve verileri korunur.

Test aşamasında `Start-TwoEmulators.cmd` dosyasını aç. Yerelde derlenmiş son APK iki cihaza kurulur. Solda StudyBuddy-Teacher, sağda StudyBuddy-Student açılır. İzole öğretmen ve öğrenci hesaplarıyla giriş yap. Normal teslimatı Cloudflare Worker yürütür. [Cloudflare kurulum rehberi](cloudflare-worker/README_TR.md)

## Saat

Her cihaz Europe/Istanbul, UTC+3 ve 24 saat gösterimine ayarlanır; otomatik saat açık, otomatik saat dilimi kapalıdır. Başlatıcı her açılışta bu ayarları kontrol eder/yeniler. Bilgisayarın Windows saati değiştirilmez.

## Ekran çözümü

Bu oturumda klasik Android Emulator Qt penceresi açılışta takıldı/çökme raporuna düştü. İki gerçek Android Emulator süreci yazılımsal grafikle penceresiz çalıştırılır ve ekranları ücretsiz scrcpy ile ayrı pencerelerde gösterilir. Bunlar görsel maket değildir; uygulama, Android bildirim paneli, ağ ve iki ayrı kullanıcı oturumu gerçek Android cihaz süreçlerinde çalışır.

Yerel araç: .local-tools/scrcpy-win64-v5.0.1. Bu klasör Git'e konmaz. Yeni bilgisayarda resmî Windows ZIP paketini https://github.com/Genymobile/scrcpy/releases/tag/v5.0.1 adresinden indirip .local-tools altına çıkar. Doğrulanan SHA-256: b12a2c4ee8be317422451fc7dcf8ee20a71b5ea7ef9ad73ddd825a25316227a5. Windows'a kalıcı kurulum veya ücretli hizmet gerekmez.

Yeni bilgisayarda Android SDK, Android 14 Google APIs x86_64 imajı ve bu iki AVD hazırlanmış olmalıdır. Başlatıcı mevcut başka bir AVD aynı portu kullanıyorsa o cihazın verilerini silmeden durur. Her cihaza 2 GB RAM, 2 çekirdek ayrılır; sunumda gereksiz uygulamaları kapatmak faydalıdır.

## Öğrenci seçimi

Select Students açılınca yönetici tarafından öğrenci rolü hazırlanmış, etkin tüm kayıtlı öğrenciler listelenir. Arama veya UID yazma alanı yoktur. İsim/e-posta listede gösterilir; kutucuklarla tek tek ya da Select All ile seçilir. Aynı bileşen ödev/sınav/duyuruda ilgili alıcı kapsamını korur.

## Testi tekrar çalıştırma

İki cihazın da tamamen açılması, güncel uygulama ve test APK'larının birlikte kurulması gerekir. Test yalnız boş oturumlu deneme cihazlarını kabul eder; açık kişisel hesabın yerine giriş yapmaz. FIREBASE_CLI_ROOT kurulu firebase-tools paketini göstermelidir. Node.js ile tests/live-two-device-workflow.cjs çalıştırılır. Test geçici öğretmen ve iki öğrenci hesabı açar; gerçek öğretmen ekranında seçim yapar, Send Now'a basar, diğer cihazdaki gerçek FCM bildirimine dokunarak bağlı dersi doğrular. Seçilmeyen öğrenciye mesaj gitmediğini de kontrol eder. Sonunda geçici hesap/belgeleri temizler ve dizini yeniden eşitler. Kesinti halinde --cleanup kullanılmalıdır. Parolalar yalnız Git'in yok saydığı verification/private altında tutulur.

Android Emulator grafik seçenekleri: https://developer.android.com/studio/run/emulator-troubleshooting
scrcpy resmî kaynak: https://github.com/Genymobile/scrcpy
İlk temiz Android açılışında öğretmen cihazında System UI yanıt vermiyor uyarısı görüldü. Sistem arayüzü yeniden başlatılarak kapatıldı; uygulama verisi silinmedi. Sunumdan önce iki ekranın da yanıt verdiğini kontrol et.

27 Kasım son canlı test PASS: öğretmen ekranında yazmadan tam listeden seçim ve UID kaydı, Send Now, diğer emülatörde gerçek FCM ve fiziksel sistem bildiriminden bağlı derse geçiş doğrulandı. Seçilmeyen öğrenciye mesaj gitmedi. Geçici hesaplar ve belgeler temizlendi. verification/two-device-live-result.json ayrıntıları içerir.

Kapatmak için Stop-TwoEmulators.cmd kullan. Yalnız ekran penceresini kapatmak arkadaki Android'i durdurmaz; durdurucu iki özel AVD'nin adını doğrulayarak belleği serbest bırakır. Sistem arayüzü yeniden başladıktan sonra görüntü eski karede kalırsa iki ekran penceresini kapatıp Start-TwoEmulators.cmd ile yeniden aç. Ekranlar son kontrolde güncel Türkiye saati ve StudyBuddy giriş formuyla doğrulandı.
