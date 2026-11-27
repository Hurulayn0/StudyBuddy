# StudyBuddy bulut bildirimleri

## Nasıl çalışır?

Send Now, mevcut Firestore kuyruğuna yazar. Worker her dakika bekleyen duyuruları ve vadesi gelen planlı duyuruları sorgular. Firestore ve Firebase Auth üzerinden öğretmeni, öğrenciyi, eşleşmeyi ve varsa ders veya ödev/sınav üyeliğini doğrular. Öğrencinin gelen kutusuna yazar, kayıtlı Android aygıtları için FCM HTTP v1 çağrısı yapar ve sonucu öğretmenin geçmişine yansıtır. Cihaza sadece alıcı ve duyuru kimlikleri gider. Android, bildirimi yerel olarak gösterir ve mevcut duyuru ekranını açar.

Worker 30 dakikada bir mevcut öğrenci dizinini Firebase Auth ve Firestore profilleriyle eşitler. Eşitlemenin tamamı başarılı olduğunda güncel dizini yazar. Gönderim sırasında ilgili Auth hesapları ayrıca kontrol edilir.

Yerel görsel ek desteği, öğretmenin sıkıştırılmış JPEG ekini öğrencinin mevcut Firestore gelen kutusu belgesine taşır. FCM veri yükü aynı kimlikleri taşır. Görsel kullanımı Firestore kotasını paylaşır. Yeni alan, yanıt ve kişisel ödev ilerlemesi kuralları ayrı onayla yayımlanır.

| Geçmiş | Anlamı |
| --- | --- |
| Pending | Kuyrukta, planlı veya işleniyor |
| Sent | FCM tüm hedef öğrenciler için en az bir push kabul etti ve başka push hatası kaydedilmedi |
| Partial | Gelen kutusuna yazıldı ve hedeflerin bir bölümünde cihaz kaydı, erişim ya da FCM kabulü eksik kaldı |
| Failed | Duyuru reddedildi veya gelen kutusuna yazılabilen uygun öğrenci bulunamadı |

Telefon teslimi cihazda ayrıca doğrulanır. Worker, FCM çağrısından önce Firestore’da cihaz ve token için gönderim kaydı oluşturur. Yanıt kaybolursa sonucu belirsiz olarak işler. Aynı çağrıyı yinelemek çift bildirime neden olabileceğinden belirsiz sonuç yeniden gönderilmez. Kesin olarak geçersiz token, arada yenilenmemişse silinir. Öğretmen geçersiz token nedeniyle yeniden gönderdiğinde daha önce kabul edilmiş kayıtlar korunur.

Android 13 ve sonrasında uygulama ilk öğrenci oturumunda sistem bildirim iznini ister. Bildirimler, yüksek önem düzeyli kanal ve varsayılan Android bildirim sesi kullanır. Android izinleri, kanal ayarları, sessiz mod ve Rahatsız Etmeyin geçerlidir. Android 11 ve sonrasında eski düşük önemin ve sesin kullanıcı seçimi olmadığı doğrulanabiliyorsa yeni kanal kullanılır. Kullanıcı seçimi olan ve tercihin belirlenemediği eski kanallar korunur. Böyle bir cihazda Ayarlar → Uygulamalar → StudyBuddy → Bildirimler → Teacher announcements bölümünden tercih değiştirilebilir. Normal kapanış ve Android’in Ayarlar ekranındaki Zorla durdur işlemi farklı sistem durumlarıdır. Zorla durdurulan uygulamaya teslim için kullanıcının uygulamayı tekrar açması gerekir. [Android bildirim kanalları](https://developer.android.com/develop/ui/compose/notifications/channels) · [FCM Android teslimi](https://firebase.google.com/docs/cloud-messaging/android/receive-messages)

## Ücretsiz plan ve kapasite

| Hizmet | Ücretsiz sınır |
| --- | --- |
| Workers Free | Hesap başına günde 100.000 Worker isteği, çağrı başına 50 alt istek, 6 eşzamanlı dış bağlantı, Cron başına 10 ms CPU ve hesap başına 5 Cron tetikleyicisi |
| Firestore Standard Spark | Bir ücretsiz veritabanı, günde 50.000 belge okuma, 20.000 yazma ve 20.000 silme, 1 GiB depolama ve ayda 10 GiB çıkış |
| FCM HTTP v1 | Ücretsiz ürün. Varsayılan proje gönderim kotası dakikada 600.000 mesaj |

[Workers Free sınırları](https://developers.cloudflare.com/workers/platform/limits/) · [Firestore kotası](https://firebase.google.com/docs/firestore/quotas) · [Firebase planları](https://firebase.google.com/pricing) · [FCM kotası](https://firebase.google.com/docs/cloud-messaging/throttling-and-quotas)

Worker çağrı başına en çok 48 dış istek ve aynı anda en çok 4 FCM çağrısı kullanır. Günde 1.488 planlı tetikleme vardır. Kuyruk boşken iki Firestore sorgusu yaklaşık 2.880 belge okuması/gün tüketir. Öğrenci dizini 30 dakikada bir eşitlenir. Örneğin 200 profilde dizin okumaları yaklaşık 9.600/gündür. Teslim, uygulama ve diğer otomasyonların kullanımı aynı Firestore kotasını paylaşır. Büyük sınıflar ve çok cihazlı alıcılar birden fazla dakikaya yayılabilir. Dizin eşitlemesinde çağrı veya belge sınırına ulaşılırsa önceki dizin korunur ve Cron hata kaydına bakılabilir.

Send Now için boş kuyrukta hedef ilk sonraki dakikalık tetiklemedir. Cron zamanlaması, kuyruk birikimi, Google çağrıları ve Android bağlantısı ek süre getirir. Gerçek gecikmeyi ölçmek için öğretmen kaydındaki `sentAt` ile `pushSentAt` farkını ve cihazın teslim zamanını kaydedin. Zamanlanmış gönderimde başlangıç noktası `scheduledFor` olmalıdır. Firestore’daki `pushErrors` ve `pushAttempts` alanları yönetici incelemesi için FCM kodunu veya belirsizlik nedenini saklar. Cloudflare Cron geçmişi ve Worker logları, CPU aşımı veya Firestore’a bağlanılamaması gibi kuyruk düzeyindeki hataları gösterir.

## Canlı kurulum

1. Cloudflare hesabında **Workers Free**, Firebase projesinde **Spark** seçili olsun. Mevcut `studybuddy-78253` projesinde Cloud Firestore API, Firebase Cloud Messaging API ve Identity Toolkit API erişimini kontrol edin.
2. Google Cloud IAM’de yalnızca bu Worker için bir servis hesabı oluşturun. Firestore için `roles/datastore.user`, Firebase Auth kullanıcılarını okumak için `roles/firebaseauth.viewer` ve FCM için `cloudmessaging.messages.create` izni verin. FCM iznini içeren özel rol veya `roles/firebasecloudmessaging.admin` kullanılabilir. Service account OAuth, Firestore kuralları yerine IAM ile yetkilendirilir. Worker bu nedenle her gönderimde uygulamadaki erişim ilişkilerini yeniden doğrular. [Firestore REST yetkilendirmesi](https://firebase.google.com/docs/firestore/use-rest-api) · [FCM servis hesabı](https://firebase.google.com/docs/cloud-messaging/send/v1-api)
3. Canlı indeks değişikliğine onay verildikten sonra proje kökünde `firebase deploy --only firestore:indexes --project studybuddy-78253` çalıştırın. `announcements` için iki **Collection group** indeksinin de hazır olduğunu doğrulayın. Mevcut Firestore kuralları bu gönderici için yeterli olduğu için kuralların yeniden yayınlanması gerekmez.
4. Canlı Worker yayınına onay verildikten sonra `cloudflare-worker` içinde Cloudflare hesabınıza `npx wrangler login` ile bağlanın. Servis hesabı JSON’unu proje klasörü dışında geçici olarak tutun ve tamamını `npx wrangler secret put FIREBASE_SERVICE_ACCOUNT` istemine girin. Bu komut canlı bir Worker sürümü oluşturabilir. Anahtarı Android projesine, GitHub’a veya sohbet mesajına koymayın. [Cloudflare Worker secrets](https://developers.cloudflare.com/workers/configuration/secrets/)
5. Worker Cron’u devralmadan önce mevcut masaüstü göndericisini kapatın ve başlamış teslimlerin bitmesini bekleyin. `npx wrangler deploy` ile iki Cron’u yayınlayın. Cloudflare panelinde tetikleyicileri ve logları kontrol edin. Cron değişikliklerinin yayılması 15 dakikaya kadar sürebilir. CMD dosyasını geçiş ve geri dönüş için saklayın. [Cloudflare Cron Triggers](https://developers.cloudflare.com/workers/configuration/cron-triggers/)
6. Test öğretmeni ve test öğrencisiyle Send Now ile planlı gönderimi deneyin. Öğrencide bildirim izni, heads-up, ses, panel, dokunarak açma ve gelen kutusunu kontrol edin. Uygulama öndeyken, arka plandayken ve normal kapanıştan sonra ayrı ayrı deneyin. Geri dönüşte önce Worker Cron’larını kaldırın ve varsa işlemdeki Firestore kilitlerinin bitmesini bekleyin, ardından masaüstü göndericisini başlatın.

## Yerel test

Proje kökünde `node --test cloudflare-worker/test/google.test.mjs` ile OAuth imzasını, FCM mesaj biçimini ve alt istek sınırını sınayın. Firebase Auth ve Firestore emülatörlerini `demo-studybuddy` projesiyle başlatın. `FIRESTORE_EMULATOR_HOST=127.0.0.1:8080` ve `FIREBASE_AUTH_EMULATOR_HOST=127.0.0.1:9099` ortam değişkenleriyle `node --test cloudflare-worker/test/emulator.test.mjs` komutunu çalıştırın. Bu testte FCM yanıtları taklit edilir. Wrangler paketi `npx wrangler deploy --dry-run` ile canlıya yazmadan kontrol edilebilir.
