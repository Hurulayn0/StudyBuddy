# StudyBuddy – ücretsiz bildirim gönderimi

Firebase projesi Spark planında kalır. Faturalandırma kapalıdır. Cloud Functions/Cloud Run kullanılmaz. FCM ve mevcut Firestore ücretsiz kotaları kullanılır; kota dolarsa işlemler durabilir, ücretli plana otomatik geçiş yapılmaz.

## Kullanım

1. Proje klasöründeki Start-FreeSender.cmd dosyasına çift tıkla.
2. Açılan gönderici penceresini açık tut; bilgisayar internete bağlı ve uykuya geçmemiş olsun.
3. Android uygulamasında öğretmen hesabıyla duyuruyu kaydet ve Send'e bas. Öğrenci hesabında bildirim izni açık olmalı.
4. Kuyruk varsayılan olarak 60 saniyede bir kontrol edilir. Gönderici kapalıyken duyurular kuyrukta bekler; tekrar açılınca işlenir.
5. Durdurmak için gönderici penceresinde Ctrl+C kullan. Bilgisayarı yeniden açınca başlatıcıyı yeniden çalıştır.

Gönderici ayrı bir güvenilir bilgisayar sürecidir. Telefon uygulamasına servis hesabı veya yönetici anahtarı konmaz. Bu bilgisayardaki mevcut Firebase CLI oturumunu bellekte kullanır; yeni kimlik bilgisi dosyası oluşturmaz. Firebase oturumunun süresi/revokasyonu nedeniyle giriş hatası olursa firebase login --reauth çalıştırılmalıdır. Göndericiyi tek pencerede çalıştır.

## Gereksinimler

Node.js 22+, functions dizininde npm ci, Firebase CLI ile yetkili proje oturumu. Start-FreeSender.ps1 Node ve CLI kurulumunu otomatik bulur. Gerekiyorsa -FirebaseCliRoot parametresiyle kurulu firebase-tools dizini verilebilir. Başlatıcı üretim projesini studybuddy-78253 olarak sabitler ve emülatör değişkenlerini temizler.

Geliştirici alternatifi: functions/local-sender.js. --check yalnız bağlantı kontrolü, --once tek tarama yapar. SENDER_INTERVAL_SECONDS en az 15 olmalıdır; varsayılan 60 saniye Firestore okuma tüketimini sınırlar. Bir öğretmen için boş kuyruk sorguları günde yaklaşık 1.440 minimum okuma tüketir; profil taraması ve gerçek veri okumaları buna eklenir. Bu kurulum küçük sınıf/demo içindir; ücretsiz kota sınırsız değildir. SENDER_TEACHER_UID yalnız yalıtılmış test/tek öğretmen kapsamı içindir.

## Güvenlik ve teslim anlamı

Mobil istemci yalnız kendi öğretmen taslağını kuyruğa alabilir; öğrenci inbox/device okuma yetkileri Firestore kurallarıyla korunur. Sunucu gönderimi öğretmen rolü, öğrenci rolü, öğretmen-öğrenci üyeliği ve varsa ders/ödev üyeliğini yeniden kontrol eder. İşlem kilidi ve push deneme kayıtları korunur. FCM kabulü, telefonun görüntülediği anlamına gelmez. Belirsiz gönderim hatalarında otomatik tekrar engellenir; bu durumda pushUnconfirmed artabilir. Android istemcisi yinelenen mesajları da tekilleştirir.

## Canlı doğrulama – 26 Kasım 2026

- Yalnız Firestore kuralları ve coursework indeksi onayla yayımlandı; indeks READY.
- Dağıtım sonrasında billingEnabled=false doğrulandı. Cloud Functions API açılmadı.
- Geçici öğretmen gerçek Firebase Auth oturumuyla canlı kurallara uygun taslak oluşturdu ve kuyruğa aldı; gönderici öğrenci inbox kaydını yazdı ve gerçek FCM gönderdi. Bu test öğretmen mobil arayüzüne tıklama yerine aynı yetkili istemci yazılarını REST üzerinden uygular.
- Otomatik cihaz kaydı, ön plan, arka plan, süreç kapalı teslim, tekrar mesaj tekilleştirme ve fiziksel sistem bildiriminden içeriği açma geçti.
- Geçici hesaplar, pushAttempts dahil yalnız onlara ait belgeler temizlendi; cihazdan çıkış yapıldı.
- Backend emülatör testleri: dört grup PASS; yetkisiz erişim, alıcı üyeliği, tekrarlar, aktif kilidi atlama ve eski kilitten kurtulma dahil. FCM bu emülatör testlerinde taklittir; cihaz testi gerçek FCM'dir.

Kanıtlar: verification/free-live-transport.json, free-live-run.txt, free-worker-delivery.txt, free-firestore-deploy.txt, free-cloud-readiness.json, free-sender-final-tests.txt. Yeniden çalıştırmak için tests/live-push-transport.cjs --free-sender kullanılır; yalnız ayrılmış test emülatöründe. Geçici parolalar/tokenlar verification/private altında yok sayılır ve başarılı temizlikte silinir. Kesinti olursa --cleanup kullan.

Ücretli Function adaptörü yalnız alternatif kaynak olarak korunur; ücretsiz kullanımda deploy edilmez.

Resmî kaynaklar: https://firebase.google.com/pricing/ ve https://firebase.google.com/docs/projects/billing/firebase-pricing-plans
Android 17 toplu test sınırlaması: 2 GB ve geçici 3 GB emülatör koşularında sistem lowmemorykiller test sürecini öldürdü; tam paket geçmedi. Önceki hedefli altı test geçmişti. Canlı ücretsiz gönderim doğrulaması Android 14 cihazında başarılıdır.

Emülatör anlık görüntüden açıldığında eski uygulama APK'sını geri getirebilir. Cihaz testi öncesi her zaman hem app-debug.apk hem app-debug-androidTest.apk birlikte kurulmalıdır; yalnız test APK'sını güncellemek eksik sınıf hataları oluşturur.

Son Android 14 toplu koşu: 6 PASS, 8 açık parametre gerektiren test SKIP; JUnit toplam 14. Kanıt verification/free-api34-matched-suite.txt. Son npm audit 0 açık. Gönderici kullanıcıya görünür konsolda başlatıldı; bilgisayar yeniden açılınca Start-FreeSender.cmd yeniden çalıştırılmalıdır.
