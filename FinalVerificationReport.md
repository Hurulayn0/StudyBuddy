# StudyBuddy — Türkiye saati, tam öğrenci listesi ve iki emülatörde canlı test

27 Kasım 2026 · b0520bf üzerine yapılan öğrenci seçimi ve iki emülatör güncellemesi.

**İstenen iki emülatör akışı PASS.** Android 14 üzerinde iki ayrı temiz AVD: StudyBuddyTeacherDemo / emulator-5556 ve StudyBuddyStudentDemo / emulator-5558. Önceden açık kullanıcı oturumları bulunan Pixel cihazlarına ait veriler silinmedi. İki deneme cihazında Europe/Istanbul, UTC+3, otomatik saat ve 24 saat gösterimi ayarlandı. Son canlı koşuda her iki cihazın bilgisayara göre saat farkı yaklaşık 1 saniye idi; Windows saati değiştirilmedi.

## Öğrenci seçimi

StudentChecklist içindeki arama metin alanı kaldırıldı. Select Students açıldığında sunucudaki etkin, öğrenci rolü hazırlanmış kayıtların tümü ad/e-posta etiketleriyle listelenir. UID veya isim yazılmaz; kutucuklarla ya da Select All ile seçim yapılır. Ödev/sınav ve duyuru seçicilerinde mevcut ders/alıcı yetki kapsamı korunur. Test için eklenen iki öğrenci ve mevcut öğrenci birlikte listede görüldü; yeni öğrencinin kutucuğu seçilerek gerçek UID'si derse kaydedildi.

## Gerçek canlı doğrulama

- Öğretmen kendi Android ekranında Manage lessons → Select Students → kutucuk → Save students → New announcement → Send Now akışını tamamladı. Bu koşu öğretmen yazılarını REST ile taklit etmedi; gerçek Compose ekranındaki kontroller kullanıldı.
- Öğrenci diğer emülatörde farklı Firebase Auth oturumunda otomatik FCM cihaz kaydını yaptı.
- Ücretsiz masaüstü göndericisi yalnız yalıtılmış öğretmenin kuyruğunu işledi; 1 alıcı / 1 gerçek FCM kabulü doğrulandı. Mevcut kullanıcılara test mesajı gönderilmedi.
- Öğrenci Android sistem panelinde tek bildirim aldı. Sistem bildirimine gerçek panel dokunmasıyla duyuru ve bağlı ders birlikte açıldı.
- Listede bulunan fakat seçilmeyen ikinci deneme öğrencisinin gelen kutusu boş kaldı.
- Geçici öğretmen ve iki öğrenci hesabı, yalnız onlara ait belgeler ve ilişkiler temizlendi. Dizin tekrar gerçek öğrencilere eşitlendi; gizli oturum dosyası kaldırıldı.
- Debug/test APK derlemesi, 10 JVM testi ve lint geçti. Yeni iki cihaz Android testleri ve canlı akış geçti. Önceki Android 17 toplu test sınırlaması bu çalışma ile çözülmüş sayılmaz.

## Emülatörün pencere sorunu

Klasik emülatör Qt penceresi önceki çökme raporu/grafik aşamasında çalışmadı. Gerçek Android Emulator süreçleri -no-window, SwiftShader ve Vulkan kapalı olarak çalıştırıldı; resmî scrcpy v5.0.1 ile iki canlı ekran yan yana açıldı. Resmî ZIP için GitHub varlık SHA-256 değeri doğrulandı; araç yalnız Git'in yok saydığı .local-tools altında tutuluyor. Yeni ücretli hizmet veya Windows güvenlik değişikliği yapılmadı.

İlk temiz açılışta öğretmen cihazında System UI yanıt vermiyor uyarısı görüldü. Sistem arayüzü kapatılıp yeniden başlatıldı; uygulama verisi silinmedi. Son tekrarın öğrenci listesi ekran görüntüsü bu uyarı olmadan incelendi. Testlerde Firebase Auth önbelleğinin geç yüklenmesi nedeniyle cleanup/prepare aşamasına başlangıç ve yazım beklemesi eklendi; yalnız sbdual_ biçimindeki kendi geçici test oturumlarının temizliği açık test yapılandırmasıyla yapılır. Gerçek kullanıcı oturumları değiştirilmez.

Start-TwoEmulators.cmd iki deneme telefonunu yeniden açar ve yereldeki güncel APK'yı kurar. Start-FreeSender.cmd bildirim teslimi için açık kalmalıdır. Ayrıntılar TWO_DEVICE_DEMO_TR.md içinde.

Kanıtlar: verification/two-device-live-result.json, two-device-live-log.txt, two-device-teacher-send.txt, two-device-student-prepare.txt, two-device-teacher-cleanup.txt, two-device-student-cleanup.txt, two-device-student-list.png, two-device-student-opened-lesson.png, two-device-launcher-check.txt, two-device-final-screens.json, two-device-build.txt. Ekran görüntüleri ve kişisel ham çıktılar yereldir.

<details>
<summary>Önceki raporlar (güncel sonuçlar yukarıdadır)</summary>

# StudyBuddy — Select Students canlı kurulum düzeltmesi

27 Kasım 2026 · Kaynak main: b0520bf

**Sorunun kaynağı:** Arkadaşın öğrenci dizini kodunu eklemişti fakat canlı kurallar yeni directories/students yolunu içermiyordu ve ilk dizin eşitlemesi yapılmamıştı. UID'nin elle girilmesi gereken bir istemci sorunu yerine canlı kurulum eksikliği bulundu.

**Uygulanan düzeltme:** Ücretsiz Firestore kuralları ve indeksleri yayımlandı. Start-FreeSender.ps1 -SyncDirectoryOnly ile ilk dizin eşitlemesi yapıldı. UID, etkin Firebase Auth hesabıyla yönetici tarafından atanmış student rolü eşleştirilerek otomatik alınıyor; kullanıcıdan UID yazması istenmiyor. Yetkili öğretmen ad/e-posta üzerinden seçim yapabilir. Android istemcisinin tüm users koleksiyonunu listelemesine veya rollerini değiştirmesine izin verilmedi.

Canlı salt okunur kontrolde 1 uygun öğrenci ve 1 dizin kaydı bulundu; eksik UID, beklenmeyen UID veya e-posta uyuşmazlığı 0. Canlı kurallar yerel dosyayla eşleşiyor; billingEnabled=false. Yeni Auth hesabı yalnız açılınca rol ataması otomatik yapılmaz; güvenilir yönetici student rolünü hazırladıktan sonra açık masaüstü göndericisi yaklaşık beş dakikalık taramada hesaba ait UID'yi dizine ekler.

**Doğrulama:** Auth/Firestore emülatöründe sekiz test grubu PASS. Güncel debug APK, 10 JVM testi ve lint PASS. Canlı mobil öğretmen hesabıyla seçme/kaydetme bu oturumda tekrar yürütülmedi; kullanıcı hesabının parolası alınmadı veya değiştirilmedi. Son APK emülatöre kurulmak üzere hazırlandı. Yeni kontrol tests/live-student-directory-check.cjs yalnız okur ve rapora kimlik/e-posta yazmaz.

Kanıtlar: verification/student-selection-backend-tests.txt, student-directory-deploy.txt, student-directory-live-sync.txt, student-directory-live-check.json, student-selection-android-build.txt.

Bu oturumda yeni GitHub push yapılmadı. Önceki rapor aşağıda tarihsel olarak korunmuştur.

<details>
<summary>Önceki rapor</summary>

# StudyBuddy – otomatik öğrenci dizini

27 Kasım 2026 · `studybuddy-78253`

**Canlı ortama uygulanmadı.** Salt okunur kontrolde canlı `directories/students` belgesi 404, Auth listeleme çağrısı 200 döndürdü. Hiçbir canlı öğretmen profilinde eski `studentDirectory` alanı yoktu. Canlı Firestore kuralları yeni dizin yolunu içermiyor.

Önceki Android sürümü yalnız oturumdaki öğretmenin `users/{uid}.studentDirectory` alanını dinliyordu. Bu alan, elle hazırlanması planlanan öğretmene özel eşleşme listesiydi. Firebase Authentication hesabı oluşturulunca bu alanı besleyen bir senkronizasyon yoktu. Öğrenci listesi artık öğretmene açık `directories/students` belgesini dinliyor. İstemciler dizine yazamıyor. Dizin yalnız öğrenci kimliğine karşılık gelen ad ve e-posta bilgilerini içeriyor.

Spark masaüstü göndericisi başlangıçta ve varsayılan koşuda yaklaşık beş dakikada bir, aktif Auth hesaplarını sunucu yönetimli `users/{uid}.role = "student"` kayıtlarıyla eşleştiriyor. Yeni öğrenciler rol kaydı hazır olduktan sonraki başarılı taramada görünür. Android'in mevcut giriş akışı hesap ve yetkili rol kaydı bekler. Auth'ta veya profilde ad yoksa `Student` etiketi kullanılır. E-posta verisi Auth'tan gelir ve yalnız varsa gösterilir.

Ders atamasında eksik karşılıklı keşif bağlantıları oluşturulur. Öğrenci erişimi dersin üye listesine bağlı kalır. Öğretmenin duyuru seçicisi mevcut eşleşme kapsamını kullanır. Yeni ders bağlantıları eski hedefsiz duyuruların alıcılarını genişletmez. Ders ve duyuru başına 200 kişi sınırı korunur. Dizin tek Firestore belgesidir. Boyut bütçesi aşılırsa son başarılı dizin korunur ve gönderici hata bildirir.

Onaydan sonra kurallar ve indeksler yayımlanmalı, `Start-FreeSender.ps1 -SyncDirectoryOnly` ile ilk dizin oluşturulmalı ve güncel APK kullanılmalı. Yeni kayıtlara düzenli yansıması için masaüstü göndericisi normal modda açık kalmalı. Bu oturumda canlı dizine yazılmadı, canlı FCM test edilmedi, deployment veya GitHub push yapılmadı.

| Kontrol | Sonuç |
| --- | --- |
| Android APK ve test APK derlemesi, 10 birim testi ve lint | PASS · 0 lint hatası, 61 uyarı |
| Auth ve Firestore emülatör paketleri | PASS · 8 grup. Yeni öğrenci, güncellemesiz yeniden tarama, dizin yetkileri, derse atama, devre dışı bırakma ve eski duyuru alıcı kapsamı doğrulandı. FCM taklit edildi. |
| Android emülatöründe öğretmen ve öğrenci akışı | PASS · E-posta araması, tekli seçim, Select All/Deselect All, kayıt, ders geçmişi ve öğrenci gelen kutusu. Daha önce eşleşmesi olmayan ikinci öğrencinin derse ve iki yönlü keşif bağlantısına eklendiği Firestore Emulator üzerinden doğrulandı. |
| Gerçek Firebase dizin yazımı ve canlı FCM | NOT RUN |

Yerel kanıtlar: `verification/directory-firebase-emulator.txt` ve `verification/directory-android-emulator.txt`.

## Önceki canlı FCM test hazırlığı

27 Kasım 2026 · `studybuddy-78253`

Bu rapordaki yeni doğrulama ekran görüntüleri ve ham test çıktıları yereldir. GitHub kopyasında doğrulama sonuçları özetlenir.

Gerçek uçtan uca teslimat **NOT RUN**. Bu hazırlıkta canlı yazma, dağıtım, kuyruk çalıştırma, öğrenciye mesaj gönderme, GitHub push veya plan değişikliği yapılmadı.

**PASS** · 7 Firestore Emulator test grubu geçti. Öğretmenin kendi dizinini okuyabildiği doğrulandı. Diğer öğretmen, öğrenci ve oturumsuz istemci erişimleri, genel kullanıcı listeleme ve istemciden dizin yazımı reddedildi. Yetkisiz hedefler, kuyruk, zamanlama ve tekrar engelleme de test edildi. FCM emülatörde taklit edildi. Standart masaüstü başlatıcısının canlı Firestore `-CheckOnly` kontrolü geçti.

## Yayımlama önizlemesi

| Bileşen | Uygulanacak fark |
| --- | --- |
| Öğretmen profili | Mevcut öğretmen belgesine yalnız `studentDirectory.{studentUid}` eklenir. Bir karşılıklı öğretmen–öğrenci eşleşmesi ve iki ders üyeliği bu kayda uyuyor. İki üyelik belgesi, dersler ve roller değişmez. Öğrencinin Auth görünen adı boş olduğu için önizlemede `Student` etiketi kullanıldı. |
| `firestore.rules` | Öğretmen seçicisi kendi profilindeki yönetici kontrollü dizini okur. Kullanıcı koleksiyonu listelenemez ve istemciler dizini yazamaz. Başka öğretmenin profiline ve eşleşme koleksiyonuna erişim kapalı kalır. Alıcılar dizin ve varsa ders/ödev üyeliğiyle sınırlandırılır. `queued` ve `scheduled` oluşturma için öğretmen rolü, hedef ve zaman damgası doğrulanır. |
| `firestore.indexes.json` | `announcements` için `COLLECTION` kapsamlı `status ASC`, `scheduledFor ASC` bileşik indeksi eklenir. Mevcut `coursework` indeksi korunur. |

Uygulama seçicisi ile eski `users/{teacherUid}/students` eşleşme koleksiyonu ayrı kaynaklardır. Eski koleksiyon öğretmenin kendi eşleşmelerini listelemesine izin verir. Üyelik iptalinde dizin, iki yönlü eşleşme ve ders üyelikleri birlikte temizlenmelidir. Gönderici teslimattan önce geçerli öğrenci rolü ve üyeliği tekrar doğrular.

Gerçek belge yolu ve önerilen tek alan değişikliği, Git tarafından yok sayılan `verification/private/student-directory-preview.json` dosyasında bulunuyor. Dosya yalnız önizlemedir. Uygulama öncesinde belge güncelleme zamanı ve üyelikler tekrar karşılaştırılmalıdır. Kişisel veriler test kanıtına taşınmamalıdır.

## Onaydan sonraki sıra

1. Firestore zamanlama indeksini yayımla ve konsolda `READY` olmasını bekle.
2. Onaylanan dizin kaydını öğretmen profiline ekle. Eski kurallar kapsamında da profil sadece kendi kullanıcısı tarafından okunabilir.
3. Firestore kurallarını yayımla. Öğretmen hesabında `Select Students` listesini kontrol et.
4. Bekleyen canlı kayıtları incele. Test öğretmeni ve seçilen fiziksel cihaz sahibiyle test zamanını belirle. Fiziksel cihazda üretim Firebase yapılandırmalı APK, doğru öğrenci oturumu, ağ bağlantısı ve Android bildirim izni açık olmalı. Teacher announcements kanalı kullanılabilir olmalı.
5. Göndericiyi tek bir pencerede başlat. Varsayılan tarama süresi 60 saniyedir. Pencere açık ve bilgisayar çevrimiçi kalmalı.

```powershell
git diff HEAD -- firestore.rules firestore.indexes.json
powershell -NoProfile -ExecutionPolicy Bypass -File .\Start-FreeSender.ps1 -CheckOnly

# Yalnızca dağıtım ve canlı test onayından sonra
firebase deploy --only firestore:indexes --project studybuddy-78253
firebase deploy --only firestore:rules --project studybuddy-78253
.\Start-FreeSender.cmd
```

## Fiziksel cihazda kabul testi

Öğretmen **Selected Students** üzerinden yalnız onaylı test öğrencisini seçer ve alıcı sayısının **1** olduğunu kontrol eder. Her denemeye benzersiz bir test başlığı verilir. **Send Now** önce uygulama ön plandayken, sonra arka planda ve normal kapatılmışken ayrı denemelerde çalıştırılır. Android ayarlarındaki **Force stop** normal kapatma senaryosundan ayrı tutulur. **Schedule** denemesi birkaç dakika ileriye kurulur. Hedef saatten önce üç yüzeyde de yeni olay beklenmez.

| Yüzey | PASS ölçütü | Bu oturum |
| --- | --- | --- |
| Android sistem bildirimi | Bildirim panelinde o denemeye ait tek yeni StudyBuddy bildirimi görülür. Dokununca doğru duyuru açılır. Planlanan ve gözlenen saat kaydedilir. | NOT RUN |
| Uygulama içi Notifications | Test başlığı öğrenci gelen kutusunda bir kez görünür. Başlık ve bağlantılı içerik öğretmenin oluşturduğu kayıtla eşleşir. | NOT RUN |
| Öğretmen Notification History | Aynı başlık önce kuyruğa alınır, sonra `Sent · FCM accepted` olur. Kayıt tek alıcı ve FCM kabulü gösterir. `Partial` veya `Failed` ayrı kaydedilir. | NOT RUN |

Her koşuda üç sonuç ayrı işaretlenir. FCM kabulü öğretmen görünümünü, fiziksel cihaz gözlemi Android teslimatını doğrular. Test raporuna erişim tokenı, cihaz kayıt anahtarı, parola veya öğrenci e-postası eklenmez.

## Önceki canlı gönderici erişim kontrolü

27 Kasım 2026 · Firebase projesi `studybuddy-78253`

**Masaüstü göndericisinin Firestore erişimi düzeltildi.** Eski `--check` çağrısı `functions/local-sender.js` içinde `projects/studybuddy-78253/databases/(default)/documents/users` koleksiyonuna Admin SDK ile `RunQuery` gönderirken gRPC 7 döndürüyordu. Normal çalışma da öğretmenleri bu koleksiyonda sorgular. Gönderici Firebase CLI'nin varsayılan Google kullanıcısıyla kimlik doğruluyordu. Aynı oturumun REST sorgusu ve IAM kontrolü geçti.

Eski kod Firestore'a uygulamanın Google Auth istemcisini veriyordu. Bu istemci OAuth başlığını bir `Headers` nesnesinde döndürüyordu. Kurulu gRPC sürümü ise başlıkları `Object.keys` ile okuyordu. Sentetik başlık testinde eski istemcinin Authorization alanı bu yöntemle görünmedi. Firestore artık bellekteki CLI kimlik bilgisinden kendi uyumlu istemcisini oluşturuyor. Başlatıcı destekleyen Node sürümlerinde Windows sertifika deposunu kullanıyor. Güncellenen standart başlatıcının salt okunur `-CheckOnly` koşusu geçti.

Canlı kuralların içeriği `HEAD` ile eşleşti. Çalışma ağacındaki kurallar öğrenci dizini, alıcı kapsamı ve zamanlama için daha yeni. Admin SDK sorgusunu IAM yönetiyor. Android uygulamasının yetkilerini Firestore Security Rules yönetiyor. Bu düzeltme dosyadaki veya canlıdaki erişim kurallarını değiştirmedi.

Canlı envanterde 1 öğretmen, 1 öğrenci ve iki yönü de mevcut 1 eşleşme bulundu. Öğretmene özel dizin henüz yok. Derslerdeki 2 üyelik kaydı mevcut eşleşmeye uyuyor. 1 öğrenci cihaz kaydı var. Kontrol anında `queued` ve `scheduled` kayıt sayısı sıfırdı. Coursework indeksi hazır. `announcements` zamanlama indeksi canlıda yok.

| Kontrol | Sonuç |
| --- | --- |
| Standart başlatıcı ve canlı Firestore `RunQuery` | PASS |
| Canlı IAM kontrolü, Firestore okuma/yazma ve `cloudmessaging.messages.create` | PASS |
| FCM HTTP v1 `validate_only` ve kayıtlı cihaz için Admin SDK dry-run | PASS. Cihaza mesaj gönderilmedi. |
| Firebase CLI üzerinden yalıtılmış Firestore Emulator paketi | PASS. Yetkilendirme, cihaz kaydı temizliği, kuyruk, zamanlama ve tekilleştirme. FCM taklit edildi. İlk doğrudan JAR çalıştırması bir yetki testi için HTTP 500 döndürdü. CLI koşusu başarılı oldu. |
| Spark faturalandırma kontrolü | PASS. `billingEnabled=false`. |
| Gerçek canlı FCM teslimatı | NOT RUN |

**Canlı Android teslimatı NOT RUN.** Onay sonrası mevcut eşleşmeden öğretmenin `studentDirectory` alanını doldurmak ve yeni Firestore kurallarıyla indeksi yayımlamak gerekiyor. Güncel göndericiyi başlatıp ayrılmış bir test cihazında gerçek teslimat doğrulanmalı. Bu oturumda canlı dağıtım, IAM değişikliği, ücretli plana geçiş veya GitHub push yapılmadı.

Kontrol komutu `powershell -NoProfile -ExecutionPolicy Bypass -File .\Start-FreeSender.ps1 -CheckOnly`.

## Önceki öğretmen bildirimi ve ders yönetimi doğrulaması

26–27 Kasım 2026 · Başlangıç commit'i `b49b234` · Firebase projesi `studybuddy-78253`

**Teslime hazır değil.** Güncellenen akışın canlı Firebase kuralları ve yeni zamanlama indeksi için onay gerekiyor. Masaüstü göndericisinin mevcut oturumla yaptığı canlı Firestore okuma kontrolü `7 PERMISSION_DENIED: Missing or insufficient permissions` döndürdü. Süreç kontrolünde etkin bir `local-sender.js` bulunmadı. Canlı kuyruktaki tek tek kayıtlar bu erişimle incelenemedi. Bu oturumda canlı dağıtım, plan değişikliği veya GitHub push yapılmadı.

## Kök neden ve uygulanan değişiklikler

- Lesson Management, Assignment ve Exam kayıtlarını yalnız `coursework` koleksiyonuna yazıyordu. Bu yol gönderim kuyruğu oluşturmadığı için masaüstü göndericisinin işleyeceği kayıt yoktu. Yeni dersteki coursework ve duyuru Firestore'a aynı kimlikle, atomik bir batch içinde yazılıyor. Teacher Home ve Lesson Management, duyuruları mevcut `announcements` kuyruğuna yazıyor.
- Android'deki inbox kaydı ve FCM ayrı sonuçlardır. `Pending` kuyrukta beklemeyi, `Partial` eksik push kapsamını, `Sent` FCM kabulünü gösterir. Firebase Emulator Suite, inbox yazımını ve gönderim kararını doğrular. Canlı FCM kapsamı cihazda ayrıca doğrulanır.
- Ders kartlarında Lesson Information, Assigned Students, Assignments, Exams, Announcements ve Notification History var. Yeni kayıtların ders kimliği gönderim geçmişinde saklanır. Coursework düzeltildiğinde veya silindiğinde geçmiş gönderimin ve öğrenci inbox kaydının içeriği korunur. Eski bağlantılar mevcut coursework üzerinden çözülür. Silinmiş eski coursework'e bağlı kayıtlar Teacher Home geçmişinde kalır.
- Select Students, yöneticinin yetkilendirdiği öğretmene özel dizini kullanır. Ad/e-posta araması, onay kutuları, Select All ve Deselect All desteklenir. Alıcı seçimi bağlantılı ders ve coursework üyeliğine göre daralır. Firestore kuralları açıkça seçilen alıcıları doğrular, gönderici teslimden önce rol ve üyeliği tekrar kontrol eder.
- Android bildirim izni kapatıldığında öğrenci inbox ekranında açıklama görünür. Duyuru hatırlatmalarında Snooze 10 min eylemi aynı AlarmManager kaydını yeniden planlar.
- Send Now kaydı doğrudan kuyruğa alır. Schedule seçilen tarihi bir zaman damgası olarak saklar. Mevcut Spark masaüstü göndericisi zamanı gelen kayıtları kuyruğa taşır. Gönderici çevrimdışıyken işlemler bekler. Kişisel hatırlatmalar Android AlarmManager ile çalışır.

## Doğrulama

| Test | Sonuç | Kanıt |
| --- | --- | --- |
| Firestore rol, dizin gizliliği, ders üyeliği ve alıcı kapsamı | PASS | Yerel Firebase Emulator |
| Send Now, atomik Assignment kaydı, silme sonrası geçmiş | PASS | Firebase Emulator, FCM taklidi |
| Schedule, erken çalıştırmama ve zamanı gelince tek işlem | PASS | Firebase Emulator, FCM taklidi. 30 saniyelik ayrı koşuda hedef 20:57:06.851 UTC, işlem tamamlanması 20:57:09.849 UTC, fark +2.998 sn. Testte 3.5 saniyede bir tarandı. |
| Tekrar tarama, aktif kilidi atlama ve süresi dolan kilidi kurtarma | PASS | Firebase Emulator, FCM taklidi |
| `assembleDebug`, `testDebugUnitTest`, `lintDebug`, `assembleDebugAndroidTest` | PASS | Firebase Emulator yapılandırmasıyla 10 JVM testi, 0 lint hatası, 61 lint uyarısı |
| `installDebug` | PASS | Android 16 / API 36 emülatörü |
| Android öğretmen-öğrenci akışı | PASS | Öğretmen ve öğrenci oturumu, e-posta arama, tekli/çoklu seçim, Select All/Deselect All, Assignment/Exam kaydı ve ders geçmişi, Teacher Home ve Lesson Management üzerinden General duyuru, öğrenci inbox, ders bağlantısı ve kişisel hatırlatmayı oluşturma/iptal |
| Android ders oluşturma, düzenleme, silme ve öğrenci çıkarma/yeniden atama | PASS | Oluşturulan ders kimliğiyle doğrulandı. Önceki test denemeleri, yüklenmekte olan kontrole veya listedeki ilk derse tıklıyordu. Son test doğru dersi seçti ve mevcut dersin korunduğunu doğruladı. |
| Bir dakikalık görev hatırlatması ve tek sistem bildirimi | PASS | Emülatör UTC ile plan 27 Kasım 07:56:57.139, gerçekleşme 07:56:57.205, fark +66 ms |
| 10 dakika görev erteleme ve ikinci tetikleme | PASS | Emülatör UTC ile plan 27 Kasım 08:07:04.986, gerçekleşme 08:07:05.059, fark +73 ms, tek etkin kayıt. Panelde görünürlük bu testte doğrulanmadı. |
| Duyuru hatırlatmasını düzenleme, Android tetiklemesi, Snooze ve iptal | PASS | Plan 27 Kasım 08:09:04.102 emülatör UTC, gerçekleşme 08:09:04.145, fark +43 ms. Ertelemenin 10 dakikaya ayarlandığı görüldü, ardından iptal edildi. |
| Canlı masaüstü gönderici bağlantısı | FAIL | Firestore okuması `PERMISSION_DENIED` döndürdü |
| Güncel öğretmen akışından gerçek FCM ve Android sistem bildirimi, uygulama ön planda/arka planda/süreç kapalı | BLOCKED | Canlı kurallar/indeks ve gönderici erişimi bekleniyor. Önceki canlı taşıma testi tarihsel kanıttır. |
| Android sistem bildiriminin kayıtlı PendingIntent'i ile bağlı Assignment/Exam açma | PASS | Android emülatöründe gerçek sistem bildirimi yerel olarak oluşturuldu ve kayıtlı PendingIntent çalıştırıldı. Bu senaryoda FCM kullanılmadı. |
| Android yeniden başlatma ve zaman dilimi farkı | PASS | Cihaz yeniden başlatıldı. Gözlemlenen zaman dilimi America/Los_Angeles → GMT oldu. Görev ve duyuru alarmı için kaydedilen zaman damgaları korundu. |
| Cihaz duvar saatini elle ileri/geri alma | NOT RUN | Bu turda duvar saati elle değiştirilmedi |
| Bildirim iznini reddetme uyarısı | NOT RUN | Uyarı uygulandı. Cihaz koşuları sistem bildirimi izni verilerek yürütüldü. |
| Duyuru Snooze işleminden 10 dakika sonra ikinci tetikleme | NOT RUN | Duyuru Snooze alarmı kuruldu ve iptal edildi. Gerçek ikinci tetikleme görev hatırlatmasıyla doğrulandı. |

[Android öğretmen-öğrenci testi](verification/teacher-flow-workflow-retest.txt) · [Ders yönetimi testi](verification/teacher-flow-course-final.txt) · [Firestore testleri](verification/teacher-flow-firestore-final.txt) · [Zamanlayıcı ölçümü](verification/teacher-flow-schedule-timing.txt) · [Canlı gönderici kontrolü](verification/teacher-flow-live-check.txt) · [10 dakika erteleme](verification/teacher-flow-snooze.txt) · [Alarm zamanları](verification/teacher-flow-alarm-times.txt) · [Öğrenci seçimi ekranı](verification/teacher-flow-teacher-course-membership.png) · [Öğrenci hatırlatma ekranı](verification/teacher-flow-student-reminder-scheduled.png) · [Sistem bildiriminden açılan ödev](verification/teacher-flow-linked-assignment.png) · [Sistem bildiriminden açılan sınav](verification/teacher-flow-linked-exam.png)

## Canlıya geçiş

Firebase Console'da Email/Password, kullanıcı rolleri, öğretmene özel dizin ve karşılıklı üyelik kayıtları doğrulanmalı. Onay sonrası Firestore kuralları ve indeksler yayımlanmalı, zamanlama indeksi hazır olmalı ve güncel Spark göndericisine Firestore ile FCM yetkisi sağlanmalı. Canlı FCM doğrulaması bu kurulumdan sonra öğretmen ekranından başlatılmalı. Ayrıntılar [README.md](README.md) dosyasında.

## Değişen dosyalar

- Android uygulaması: `AnnouncementStore.kt`, `AnnouncementViews.kt`, `AnnouncementNotifications.kt`, `Coursework.kt`, `SchoolLessonsActivity.kt`.
- Backend: `firestore.rules`, `firestore.indexes.json`, `functions/delivery.js`, `functions/index.js`, `functions/local-sender.js`.
- Testler: `AnnouncementDeliveryTest.kt`, `CourseManagementTest.kt`, `EmulatorWorkflowTest.kt`, `SnoozeDeliveryTest.kt`, `tests/announcement-emulator-test.cjs`, `tests/seed-device-emulator.cjs`.
- Belgeler: `README.md`, `FinalVerificationReport.md`. Bu turdaki test çıktıları `verification/teacher-flow-*` dosyalarındadır.

---

# Önceki Spark doğrulaması (tarihsel)

26 Kasım 2026 · studybuddy-78253 · Güncel ekip paylaşımı: HANDOFF_TR.md

**Ücretsiz gerçek FCM akışı çalışıyor.** Kullanıcı bilgisayar açıkken çalışan göndericiyi ve ücretsiz Firestore kuralları/indeks dağıtımını açıkça onayladı. Kurallar yayımlandı, indeks READY. Dağıtım sonrasında billingEnabled=false; Cloud Functions API etkinleştirilmedi.

Ücretli Functions yerine functions/local-sender.js, functions/delivery.js içindeki aynı rol/üyelik/teslim kodunu kullanır. Start-FreeSender.cmd kullanıcıya açık ve durdurulabilir bir gönderici başlatır. Bilgisayar kapalıyken kuyruk bekler, açıkken varsayılan 60 saniyede bir işlenir. Ücretsiz Firestore kotaları geçerlidir. Kullanım ve sınırlar FREE_SETUP_TR.md içindedir.

Canlı testte geçici öğretmen gerçek Auth ile kurallara uygun taslak/kuyruk yazdı; yerel gönderici inbox oluşturdu ve gerçek FCM gönderdi. Otomatik cihaz kaydı, ön/arka plan, süreç kapalı teslim, tekrar tekilleştirme ve fiziksel bildirime dokunarak duyuru içeriği açma PASS. Bu çalışma öğretmen mobil ekranında tıklama yerine aynı yetkili yazıları REST üzerinden yaptı. Geçici iki hesap ve alt belgeleri temizlendi, oturum kapatıldı. Kanıt: verification/free-live-transport.json.

Backend emülatör testlerinin dört grubu geçti; kuyruktan işleme, yeniden taramada tekrar göndermeme, aktif kilidi bekleme ve süresi dolan kilidi geri kazanma dahil. Güncel Google Auth API ile bağlantı kontrolü de geçti. functions bağımlılık denetimi 0 açık. Android uygulamasının önceki APK/JVM/lint doğrulamaları korunur.

Android 17 toplu test sınırlaması sürüyor: eşleşen APK çiftinde ve geçici 3 GB RAM koşusunda Android lowmemorykiller test sürecini bellek yetersizliği nedeniyle SIGKILL ile kapattı. Bu bir PASS değildir. Hedefli altı test önceki koşuda geçmişti. Kanıtlar verification/free-api37-low-memory-evidence.txt ve free-api37-3gb-system.txt. Testteki atlanacak Compose kuralları artık tembel başlatılır; bu düzenleme bellek sınırlamasını çözmedi. Gerçek ücretsiz FCM akışı Android 14 üzerinde doğrulandı.

Son Android 14 koşusu: 6 test geçti, 8 özel test atlandı (JUnit toplam 14 yöntem); gerçek bir dakikalık hatırlatma, doğrudan yanıt, bildirim stilleri ve çalışma servisi dahil. Kanıt verification/free-api34-matched-suite.txt. Son npm audit: 0 açık. Başlatıcı otomatik Node/CLI bulma kontrolü geçti; gönderici görünür kullanıcı penceresinde başlatıldı.

Önceki ücretli dağıtım önerisi iptal edilmiştir; aşağıdaki raporlar tarihsel durumdur.

<details>
<summary>Önceki kontroller ve geliştirme geçmişi</summary>

# StudyBuddy – son tamamlama kontrolü

26 Kasım 2026 · Dal main · Canlı hedef studybuddy-78253

**Tam teslim henüz tamamlanmadı.** Gerçek FCM taşıması doğrulandı; otomatik öğretmen gönderimi ve canlı yetkilendirme dağıtımı bekliyor. Blaze/faturalandırma değiştirilmedi, servis etkinleştirilmedi, canlı dağıtım ve GitHub push yapılmadı.

## Yeni doğrulananlar

- Google FCM HTTP v1 üzerinden yalnız geçici test hesabına gerçek mesaj gönderildi. Ön plan, arka plan, süreci kapalı uygulama ve tekrar mesaj senaryolarında gerçek onMessageReceived kaydı ve tek aktif sistem bildirimi doğrulandı. Ön planda heads-up ekran görüntüsü alındı. Bu, öğretmen Cloud Function tetikleyicisinin testi değildir.
- Sistem bildirimine fiziksel dokunma PushInboxActivity ekranını açtı; canlı Firestore kuralları alt belgeleri reddettiğinden kayıt yüklenemedi. Otomatik cihaz kaydı da aynı nedenle başarısız. Uçtan uca canlı senaryo PASS değildir.
- Geçici iki Auth hesabı ve yalnız onlara ait test belgeleri silindi; cihazdan çıkış yapıldı. Kimlik bilgileri/tokenlar rapora veya Git'e yazılmadı; verification/private/ yok sayılır.
- Backend firebase-admin 14.5.1 ve firebase-functions 7.4.0 sürümlerine yükseltildi. Node 22 ile uyumlu database-compat 2.1.4 sabitlendi. npm audit: 0 açık. Güncel SDK ile Firestore yetkilendirme/üyelik/duyuru testlerinin üç grubu geçti; bu testlerde FCM taklittir.
- Function kaynak ayarları minimum 0, maksimum 1 örnek, eşzamanlılık 10, bellek 256 MiB olarak hazırlandı. Bunlar harcama üst sınırı garantisi değildir.
- Android test kitaplıkları JUnit 1.3.0 ve Espresso 3.7.0'a güncellendi. Debug APK, test APK, 10 JVM testi ve lint başarılı; lint hatası yok.
- Android 14 standart koşu: 6 geçti, 7 özel test atlandı. Android 17 hedefli koşu: 6 test geçti (temel çalışma, bozuk bağlantı, bildirim gösterimi, iki hatırlatma yaşam döngüsü, çalışma servisi). Android 17 toplu koşu süreç çökmesiyle kesildi; tamamlanmış veya geçmiş sayılmaz. Özel Compose testleri dış kuralla erken atlanacak şekilde düzenlense de toplu çökme devam etti. Kök neden henüz belirlenmedi.

## Kalan zorunlu işler

1. Proje sahibinin açık Blaze ve canlı dağıtım onayı. Önceki devam talimatı bunu açıkça şart koşuyor. Mevcut faturalandırma kapalı ve Cloud Functions API etkin değil.
2. Onaydan sonra repodaki Firestore kuralları, coursework indeksi ve deliverAnnouncement Function dağıtımı. Mevcut canlı kurallar yalnız users/{uid} kök belgesini okumaya izin veriyor; cihaz/inbox/ders alt koleksiyonları kapalı. Eski kurallar yedeklendi.
3. Gerçek öğretmen arayüzünden öğrenci cihazına otomatik mesaj, otomatik cihaz kaydı, bildirimden kayıt açılışı ve yetkisiz erişim testlerinin yeniden yürütülmesi.
4. Android 17 toplu test süreci çökmesinin çözülmesi veya desteklenen cihaz matrisinde açık sınırlama olarak değerlendirilmesi. Hedefli testlerin geçmesi tüm paketin geçtiği anlamına gelmez.

Dağıtım kapsamı ve maliyet sınırları FirebaseDeploymentReview.md dosyasında. Onay gelmeden ücretli plan veya canlı dağıtım uygulanmadı.

## Kanıtlar

- verification/completion-live-transport.json ve completion-live-transport-log.txt
- verification/completion-live-foreground.png ve completion-live-opened-detail.png
- verification/completion-cloud-readiness.json ve completion-existing-live-firestore.rules
- verification/completion-backend-final.txt ve completion-npm-audit.json
- verification/completion-android-build.txt, completion-device-api34.txt
- verification/completion-device-api37-targeted.txt (6 PASS), completion-device-api37-final.txt (toplu çökme)

Yeniden çalıştırılabilir salt okunur kontrol: tests/firebase-readiness.cjs. Gerçek taşıma testi: tests/live-push-transport.cjs; yalnız ayrılmış emülatör ve geçici hesaplarla çalışır. FIREBASE_CLI_ROOT kurulu firebase-tools dizinini göstermelidir. Kesinti halinde --cleanup kullanılmalıdır. Bu test dağıtım veya faturalandırma değişikliği yapmaz.

<details>
<summary>Önceki yerel doğrulama raporu (tarihsel; yukarıdaki sonuçlar günceldir)</summary>

# StudyBuddy – güncel geliştirme ve doğrulama raporu

26 Kasım 2026 · Başlangıç commit’i: `a6f172b` · Dal: `main`

**Tam teslim: HAYIR.** Yerel geliştirme ve cihaz doğrulamaları aşağıdadır. Canlı Firebase kuralları/Function dağıtımı ve gerçek öğretmen → öğrenci FCM teslimatı yapılmadı. Firebase planı değiştirilmedi. GitHub’a push veya force push yapılmadı.

## Mevcut kod ve korunan çalışmalar

GitHub’dan `3e29c76 → a6f172b` fast-forward ile alındı; aradaki `8a3bb53` de yerel geçmişe geldi. İlk çalışma ağacında takip edilen dosya değişikliği yoktu. Önceden bulunan Firebase ekran görüntüleri, `output/` ve `tmp/` korunmuştur.

Bu sürümde öğretmen/öğrenci oturumu, ders üyeliği, gerçek ödev/sınav belgeleri, bağlı duyurular, öğretmen gönderim geçmişi, Firestore kuralları, FCM istemcisi, Functions gönderimi, yerel hatırlatmalar ve kronometre zaten bulunuyordu. Bunlar yeniden yazılmadı; kaynaklar incelendi ve aşağıdaki gerçek testlerle karşılaştırıldı. Önceki rapordaki PASS satırları bu oturumun kanıtı olarak otomatik kabul edilmedi.

## Bulunan ve düzeltilen sorunlar

1. **Alarm kalıcılığı:** `apply()` ile yazılan alarm zamanı, test işlemi hemen sonlandığında diske ulaşmayabiliyordu. Gerçek reboot öncesi görev listesi dosyada varken alarm anahtarının bulunmadığı ve sonrasında zamanın `0` okunduğu iki koşuyla görüldü. Kritik görev/duyuru planlama, iptal ve tüketim kayıtları `commit()` ile kalıcı hale getirildi.
2. **Uygulama yeniden açılışı:** görev, duyuru ve günlük hatırlatmalar yeni uygulama süreci başlarken de geri kuruluyor. Yalnızca boot alıcısına bağlı kalınmıyor.
3. **Bildirimden geri dönüş:** sistem bildirimine kayıtlı gerçek PendingIntent, manifestte tanımlanan ana ekranı içeren TaskStackBuilder kullanıyor. Detaydan Android Geri tuşuyla ana ekrana dönüş doğrulandı.
4. **Bozuk bağlantı:** eksik öğretmen/ID, hatalı yol veya bilinmeyen bağlantı türü sessizce kaybolmak yerine açıklayıcı mesaj gösteriyor. Silinen ve yetkisiz kayıtlarda mevcut güvenli hata akışı korundu.
5. **Çıkış zaman aşımı:** sekiz saniyelik bekleme uyarısı ayrı `onPending` geri çağrısı oldu. Çevrimdışı durumda oturum korunuyor; bağlantı gelince çıkış tamamlanma sonucu yalnız bir kez bildiriliyor.
6. **Bildirim gönderim sonucu:** Android’in asenkron bildirim kuyruğu hemen sorgulanarak yanlış başarısızlık dönülmesi kaldırıldı. Başarı API kabulüdür; panel görünürlüğü ayrı doğrulanır.
7. **Dil:** kalan “Yeni ders” ve bildirim izni reddi metinleri İngilizce yapıldı.
8. **Test kararlılığı:** test cihazında tam alarm izni açıkça hazırlanıyor; asenkron bildirim ekleme/iptal işlemleri bekleniyor. Uzun ve veri hazırlayan testler açık parametrelerle çalışıyor.

## Değişen dosyalar

- Uygulama: `StudyBuddyApplication.kt`, `TaskAlarmReceiver.kt`, `MainActivity.kt`, `LessonActivity.kt`, `AndroidManifest.xml`.
- Bildirimler: `AnnouncementNotifications.kt`, `PushInboxActivity.kt`, `DeviceRegistration.kt`, `NotificationActionReceiver.kt`, `DailyReminder.kt`.
- Yeni Android testleri: `CourseManagementTest.kt`, `DeviceRegistrationSignOutTest.kt`, `EmulatorWorkflowTest.kt`, `LinkedRecordValidationTest.kt`, `ReminderLifecycleTest.kt`, `ReminderRecoveryTest.kt`, `StudySessionServiceTest.kt`.
- Geliştirilen mevcut testler: `AnnouncementNavigationTest.kt`, `PresentationNotificationTest.kt`, `SnoozeDeliveryTest.kt`.
- Yerel test verisi: `tests/seed-device-emulator.cjs`. Yalnız `demo-studybuddy` emülatörünü kabul eder; parolası gerçek hesap bilgisi değildir.
- Belgeler: bu rapor ve `README.md`. Yeni kanıtlar `verification/current-*` ve `verification/*device*/` altındadır.

`firestore.rules`, `functions/index.js` ve mevcut Firestore belge yolları değiştirilmedi. Önceki veriler otomatik dönüştürülmedi veya silinmedi.

## Test ortamı ve yöntem

- Gerçek Android Emulator: Pixel 2, Android 17 / API 37, **ADB `emulator-5554`**. Gerçek bir ve on dakikalık alarm koşuları bu cihazda yapıldı; bu oturumda açılan emülatör sonrasında kapatıldı.
- Arayüz ve reboot: Pixel 3, Android 14 / API 34, **ADB `emulator-5556`**.
- Firebase: yalnız yerel Auth, Firestore ve Functions; proje **`demo-studybuddy`**. Android test sürümü `-PstudybuddyFirebaseEmulators=true` ile oluşturuldu. Son normal APK bu bayrak olmadan derlendi.
- Bu bilgisayarda eski Espresso sürümü Android 17’de `InputManager.getInstance` hatası verdi. Alarm testleri çalıştı; Compose arayüz testleri Android 14’te yapıldı. Android 17 arayüz uyumluluğu PASS değildir.
- İlk panel tıklama otomasyonu, bildirim paneli ekran görüntüsünde görünür olmasına rağmen erişilebilirlik başlığını bulamadı. Son gezinme testi **Android’e kayıtlı gerçek bildirim PendingIntent’ini** çalıştırır. Fiziksel panel dokunması ayrıca NOT RUN’dır. Pencere yarışı ve eski Espresso odağı nedeniyle başarısız denemeler kanıt klasöründe saklandı; son test Android Geri tuşunu kullanır.

## Güncel sonuçlar

| Kontrol | Sonuç | Kanıt / kapsam |
| --- | --- | --- |
| Son normal `assembleDebug`, test APK derleme, `testDebugUnitTest`, `lintDebug` | PASS | [Son derleme](verification/current-final-build.txt). 10 birim testi, 0 lint hatası; 61 uyarı. |
| `installDebug` | PASS | Gradle ile Android 17’ye kuruldu; final normal APK Android 14’e `adb install -r` ile veriler silinmeden kuruldu. |
| `connectedDebugAndroidTest` | PASS, ara sürüm | Gerçek 10 dakika argümanıyla Gradle koşusu 12 dakikada geçti. [Koşu](verification/current-gradle-retry.txt). Son kalıcılık değişiklikleri bu koşudan sonra yapıldı. |
| Son normal Android doğrudan instrumentation | PASS | [Son koşu](verification/current-final-instrumentation-retry.txt). 13 yöntem içinde 6 başarılı, 7 opt-in atlandı; 0 başarısız. Özel akışlar ayrı koşularda sınandı. |
| Firestore kuralları ve teslimat | PASS | [Yerel sonuç](verification/current-firestore.txt): ders üyeliği, öğretmen izolasyonu, rol yükseltme engeli, filtreli öğrenci sorguları, alıcılar, tekrar teslim, cihaz temizliği ve silinen bağlantı. FCM taklit edildi. |
| Hedef Node 22 ile backend tekrar kontrolü | PASS | [Node 22](verification/current-firestore-node22.txt). |
| Öğretmen/öğrenci giriş, yanlış parola ve rol ekranları | PASS, yerel | [UI koşusu](verification/current-workflow-fixed-scroll.txt). Canlı Auth hesaplarıyla yapılmış test değildir. |
| Ders bazında öğrenci ekleme, çıkarma ve yeniden atama | PASS | [Ders yönetimi](verification/current-course-management.txt), [sunucu üyeliği](verification/current-course-membership.json). Başka öğretmen ve atanmamış öğrenci kurallarda reddedildi. |
| Ders oluşturma, oda düzenleme ve silme | PASS | Android UI’da geçici ders oluşturuldu, B201 → B202 değişti ve silindi; mevcut ders korundu. [Koşu](verification/current-course-management.txt). |
| Gerçek ödev/sınav oluşturma ve öğrencide görünme | PASS, yerel | Android öğretmen ekranından iki kayıt oluşturuldu. [Öğrenci ekranı](verification/device/student-coursework.png). |
| Otomatik Functions tetiklenmesi → öğrenci gelen kutusu | PASS, yerel | Öğretmen Android’den gönderdi; yerel Function otomatik çalıştı. [UI](verification/current-workflow-fixed-scroll.txt), [Functions](verification/current-firebase-services.txt). Bu gerçek FCM değildir. |
| Ders/ödev/sınav/genel duyuru ve silinmiş/bozuk kayda gezinme | PASS, PendingIntent | `current-navigation-pendingintent-course/assignment/exam/deleted.txt` ve `current-navigation-final-general/malformed.txt`. Altı senaryo ve Geri dönüş. [Örnek detay](verification/device/student-linked-course.png). |
| Pending / Partial / Sent / Failed etiketleri | PASS, birim / emülatör | Dört birim testi ve backend taklitleri. Öğretmen Android ekranında Partial gözlendi. Gerçek Sent/Failed cihaz teslimatı sonucu değildir. |
| Gerçek bir dakikalık alarm, tek bildirim, tekrar alıcısının etkisiz kalması | PASS, önceki cihaz koşusu | [Zaman kaydı](verification/current-alarm-times.txt). Son sürümde aynı akış son normal regresyon koşusunda yeniden geçti. |
| Tamamla, iptal ve grup özeti kaldırılması | PASS | İlk final denemesi bildirim iptalini erken okudu; test artık Android’in gerçek kaldırma işlemini bekler. |
| Gerçek on dakika erteleme | PASS, bu oturumun erken sürümü | Gerçek 600.000 ms bekleme; tek aktif bildirim, bekleyen kayıt yok. Aşağıdaki zaman tablosu. Sonraki kalıcılık değişikliğinden sonra on dakikalık koşu tekrarlanmadı; son bir dakikalık ve gerçek reboot regresyonu bu değişikliği kapsar. |
| Reboot: görev VE duyuru alarmının otomatik geri kurulması | PASS | Uygulama açılmadan Android etkin alarm listesinde iki kayıt görüldü. [Etkin alarmlar](verification/current-boot-delayed-alarms.txt), [gözlem](verification/current-boot-delayed-observation.txt), [kalıcılık](verification/current-boot-delayed-verify.txt). |
| Saat dilimi ve sistem saati değişikliği | PASS, planlama | Gerçek saat dilimi değiştirildi ve geri alındı; saat geçici 60 saniye ilerletilip geri getirildi. Hedef zaman değişmedi. [Saat](verification/current-time-change.txt), [saat dilimi](verification/current-recovery-timezone.txt). Her zaman değişikliğinde ayrıca bildirimin çalması beklenmedi. |
| Kronometre / Foreground Service | PASS | Arka planda süre ilerledi; Pause/Resume/Stop PendingIntent’leri işledi ve durunca bildirim kalktı. [Cihaz regresyonu](verification/current-device-regressions.txt). |
| Çevrimdışı çıkış ve tekrar bağlantı | PASS, yerel | Sekiz saniyelik pending uyarısı bir kez, tamamlanma sıfır; ağ dönünce tamamlanma bir kez ve oturum kapalı. [Regresyon](verification/current-device-regressions.txt). |
| Canlı öğretmen → öğrenci FCM, ön/arka plan ve fiziksel cihaz | BLOCKED / NOT RUN | Canlı dağıtım ve proje sahibi adımları yapılmadı. |
| Android Studio Gradle Sync | NOT RUN | Gradle CLI derlemesi başarılıdır; IDE Sync ayrıca gözlenmedi. |

Reboot testinin ilk kısa gözlemlerinde Android’in gecikmeli boot yayını beklenmeden kontrol bitmişti. Son gerçek koşuda `sys.boot_completed` sonrası yaklaşık **31.197 ms** gözlemle iki etkin alarm görüldü; bu gerçek beklemedir, sentetik boot yayını değildir. Her iki aşamadaki opt-in testte bir yöntem çalışır, diğer yöntem atlanır; “OK (2 tests)” iki bağımsız PASS anlamına gelmez.

### Alarm zamanı kanıtı – 26 Kasım 2026, Türkiye saati (+03:00)

| Senaryo | Planlanan | Gerçek bildirim postTime | Fark |
| --- | --- | --- | --- |
| Bir dakika | 20:41:28.270 | 20:41:28.280 | +10 ms |
| On dakika erteleme; aksiyon 20:41:29.649 | 20:51:29.653 | 20:51:29.689 | +36 ms |

[Ham zamanlar](verification/current-alarm-times.txt). On dakikalık test Android aktif bildirim koleksiyonunu doğruladı; o koşuda `shadeVisible=false` olduğundan panel ekran görüntüsü başarı kanıtı sayılmadı.

## Bildirim türleri

| Tür | Kod | Bu oturumdaki doğrulama |
| --- | --- | --- |
| Basic | Var | PASS; Android kaydı ve panel görüntüsü. |
| Local | Var | PASS; gerçek zamanlı alarm. |
| FCM Push | Var | BLOCKED; canlı teslimat yok. |
| Heads-up | Yüksek önem kanalı | Görsel heads-up tekrar gözlenmedi: NOT RUN. |
| Ongoing / Foreground Service | Var | PASS; gerçek servis yaşam döngüsü ve ongoing bayrağı. |
| BigTextStyle / InboxStyle / Grouped / Group Summary | Var | PASS; son ReminderLifecycleTest gerçek Android şablonları, grup anahtarı, özet bayrağı ve satırları doğruladı. |
| Action Buttons | Var | PASS; Complete, Snooze, Pause, Resume, Stop alıcıları. Panelde her düğmeye fiziksel dokunma ayrı test değildir. |
| Direct Reply | Var | PASS; gerçek RemoteInput verisi alıcıda işlendi, yanıt metni yeni bildirime yazıldı. |
| BigPictureStyle | Var | PASS; [genişletilmiş panel](verification/device-final/presentation-Big-picture.png). |
| RemoteViews | Var | PASS; [özel yerleşim](verification/device-final/presentation-Custom-layout.png). |
| Progress | Var | PASS; [3/5 çubuk](verification/device-final/presentation-Progress.png). |
| MediaStyle | Demo | PASS, yalnız yerleşim; [panel](verification/device-final/presentation-Media-style.png). Müzik oynatmaz. |
| CallStyle | Demo | BLOCKED; Android uygun çağrı oturumu olmadan reddetti. Gerçek çağrı altyapısı yok; başarı yazılmadı. |

## Kalan teslim adımları ve sınırlar

1. Proje sahibi canlı `studybuddy-78253` için Auth kullanıcı/rollerini, karşılıklı öğretmen–öğrenci kayıtlarını, ders üyeliklerini ve mevcut dizinleri doğrulamalı. Blaze durumu bu oturumda kontrol edilmedi.
2. Açık onaydan sonra kurallar/dizinler ve Cloud Function yayımlanmalı. FCM HTTP v1 ve çalışma zamanı kimliği izinleri kontrol edilmeli. Bu oturumda bu işlemler yapılmadı.
3. Sonra iki gerçek hesap/cihazla foreground/background/kapalı uygulama, token yenileme, hesap değişimi, gerçek push, heads-up ve panel dokunması test edilmeli. Sent etiketi FCM kabulünü belirtir; telefon ekranını garanti etmez.
4. Node bağımlılık denetimi **9 moderate, 0 high, 0 critical** bildirdi. Önerilen kök SDK güncellemeleri major sürüm değiştiriyor; otomatik `audit fix --force` uygulanmadı. [Denetim](verification/current-npm-audit.json).
5. Kişisel görev listesi mevcut tasarımda cihazın yerel `TaskStore` listesinde tutuluyor; hesap başına yerel veri ayrımı eklenmedi. Eski yerel veriler otomatik Firestore’a taşınmadı.
6. Android 17’de eski Espresso uyumsuzluğu, çoklu ekran boyutu, izin reddi ve bütün çevrimdışı ekran hata durumları ayrıca ele alınmalı. Bu oturum tüm cihaz/işletim sistemi kombinasyonları için teslim garantisi değildir.

APK: `app/build/outputs/apk/debug/app-debug.apk` (normal debug, `USE_FIREBASE_EMULATORS=false`). [APK kimliği](verification/current-apk.txt). Son kurulum ve soğuk açılış başarılı: [başlatma](verification/current-final-launch.txt). Değişiklikler çalışma ağacındadır; commit/push yapılmamıştır. Aşağıdaki rapor önceki geliştiricinin tarihsel kaydı olarak korunmuştur; güncel sonuçlarla karıştırılmamalıdır.

---

<details>
<summary>Önceki geliştiricinin arşiv raporu</summary>

# StudyBuddy son doğrulama raporu

26 Kasım 2026 · `main` · Android Emulator, Android 16 / API 36 · Firebase `demo-studybuddy`

Canlı Firebase dağıtımı yapılmadı ve GitHub'a push yapılmadı. Önceki yedek dalı korundu. Cihaz gözlemleri Android emülatöründen alındı.

## Son güncelleme

### Erişim ve mevcut veriler

- `users/{teacherUid}/lessons/{lessonId}.students` dersi alan öğrencilerin listesidir. Öğretmen **Manage lessons → Assign students** üzerinden ekleme ve çıkarma yapabilir. Öğretmen listesindeki mevcut öğrenciler aday olarak kalır.
- Ders, öğrenci, ödev ve sınav belgelerinin mevcut yolları ve kimlikleri korunur. Eski derste ders listesi yoksa öğretmen o dersi görmeye devam eder. Öğrenci erişimi için ders listesi onaylanarak eklenir. Önceki genel öğretmen kaydı otomatik olarak tüm derslere kopyalanmaz.
- Bir öğrenci ödev veya sınavı görmek için ders listesinde ve kaydın alıcı listesinde bulunmalıdır. Öğrenci profilleri ve başka öğretmenin yönetim belgeleri kendi kurallarıyla korunur. Ders ve ödev belgelerindeki alıcı UID listeleri bu belgelere erişen kişilerce okunabilir.
- Duyuru taslağında öğretmen kendi dersini, ödevini veya sınavını seçebilir. İşlev gönderim sırasında ders üyeliğini ve ödev veya sınav alıcılarını yeniden denetler. Android ve uygulama içi bildirim ortak detay ekranını açar. Silinmiş veya artık erişilemeyen bağlantıda açıklayıcı mesaj gösterilir.

### Firebase Console ve dağıtım

1. **Project settings → General** altında Android uygulamasının paket adını `com.studybuddy.app` ve proje kimliğini doğrulayın. İndirilen istemci yapılandırmasını `app/google-services.json` olarak kullanın.
2. **Authentication → Sign-in method** altında Email/Password sağlayıcısını ve ayrı öğretmen ile öğrenci hesaplarını doğrulayın. **Firestore Database → Data** altında rol belgelerini, mevcut karşılıklı öğretmen/öğrenci kayıtlarını ve gerçek ders listelerini gözden geçirin.
3. **Firestore Database → Indexes** altında mevcut tanımları karşılaştırın. Canlı projede kullanılan diğer dizinleri proje dosyasıyla birleştirin. Yeni `coursework` dizininin hazırlanmasını bekleyin. Eski derslerin gerçek listelerini Console üzerinden dağıtımdan önce veya yeni kurallar altında öğretmen ekranından kaydedin. [Firestore dizin belgeleri](https://firebase.google.com/docs/firestore/query-data/indexing)
4. **Project settings → Cloud Messaging** bölümünde FCM HTTP v1'i doğrulayın. Google Cloud IAM ekranında işlevin çalışma zamanı kimliğine Firestore okuma/yazma ve `cloudmessaging.messages.create` yetkilerini verin. Admin SDK çalışma zamanı kimliğini kullanır. [Firebase FCM HTTP v1 belgeleri](https://firebase.google.com/docs/cloud-messaging/send/v1-api)
5. Functions dağıtımı proje sahibi onayı ve Blaze planı gerektirir. `ANNOUNCEMENT_REGION` değerini Firestore veritabanı konumu ve mevcut işlevle uyumlu seçin. Onaydan sonra proje kökünden aşağıdaki komutlar kullanılabilir. [Firebase Functions dağıtım belgeleri](https://firebase.google.com/docs/functions/get-started)

```powershell
firebase.cmd login
firebase.cmd projects:list
firebase.cmd deploy --only "firestore:rules,firestore:indexes" --project studybuddy-78253
firebase.cmd deploy --only "functions:deliverAnnouncement" --project studybuddy-78253
firebase.cmd functions:list --project studybuddy-78253
```

Dağıtım sonrası Google Play Services içeren Android cihazda bildirim iznini açın. Öğretmen taslağını sıraya alın. Firestore gelen kutusunu, FCM kabul durumunu ve öğrencinin sistem paneli ile tıklama sonucunu ayrı ayrı kontrol edin.

### Son test sonuçları

Android 16 / API 36 kullanıldı. Erteleme cihazı `emulator-5572` (ADB `127.0.0.1:5573`). Arayüz ve yönlendirme cihazı `emulator-5574` (ADB `127.0.0.1:5575`).

| Test | Sonuç | Kanıt |
| --- | --- | --- |
| `assembleDebug`, `lintDebug` | PASS | Standart debug koşusu başarılı. [Gradle](verification/followup-gradle.txt) |
| `testDebugUnitTest` | PASS | On test geçti. Yeni durum testleri Pending, Partial, Sent ve Failed etiketlerini doğruladı. [Gradle](verification/followup-gradle.txt) |
| Firestore Emulator ve ders bazında yetki | PASS | Önce eski ders, yetkisiz öğrenci, başka öğretmen ve geniş sorgu reddedildi. Atama sonrası yetkili sorgular geçti. Ders kaydı kaldırılınca ders ve sınav okumaları yeniden reddedildi. [Firestore](verification/followup-firestore.txt) |
| Firestore teslimat regresyonu | PASS | Eski bağlantısız duyuru, okundu işareti, alıcı filtresi, tekrar işleme, cihaz kaydı ve bağlantılı teslimat denendi. FCM istemcisi taklit edildi. [Firestore](verification/followup-firestore.txt) |
| Sent, Failed ve kısmi teslimat verileri | PASS | Otomatik testte FCM kabulü, sıfır yetkili alıcı, gelen kutusu teslimi ve kısmi kabul ayrı doğrulandı. Kabul etiketi telefon ekranını garanti etmez. [Gönderim testleri](verification/followup-firestore.txt) · [Android durum etiketleri](verification/followup-gradle.txt) |
| 10 dakika erteleme | PASS | Gerçek Android bildirim aksiyonu 18:57:33.656 TRT'de çalıştırıldı. Android 19:07:33.674 için alarm kurdu ve 19:07:33.718'de yeni bildirim oluşturdu. Tek aktif kayıt kaldı. Beş saniye sonra gönderim zamanı değişmemişti ve bekleyen alarm silinmişti. İlk panel yakalamasında bildirim görünmedi. [Alarm kaydı](verification/followup-snooze-alarm.txt) · [Android testi](verification/followup-snooze.txt) · [İlk panel yakalaması](verification/followup-snooze-shade-check.png) |
| Gerçek öğretmen ve öğrenci akışı | PASS | Öğretmen mevcut listeden öğrenciyi derse ekledi, bağlı ödev ve duyuru oluşturdu. Öğrenci yalnızca atanmış dersi gördü. Tasks ekranı ilgili ödev ve sınavı gösterdi. [Atama](verification/followup-lesson-membership.png) · [Taslak](verification/followup-linked-composer.png) · [Ders listesi](verification/followup-student-lessons.png) · [Ödev ve sınav](verification/followup-student-coursework.png) |
| Android öğretmen geçmişinde Pending ve Partial | PASS | Gönderim sıraya girdi. Yerel Firestore işleyicisi bir gelen kutusuna yazınca görünüm Partial oldu ve FCM kabulü sıfır gösterildi. [Pending](verification/followup-pending.png) · [Partial](verification/followup-partial.png) |
| Uygulama içi navigasyon ve silinen kayıt | PASS | Öğrenci Notifications kartına dokundu. Bağlı ödev detayı ve ayrı silinmiş ders senaryosunda açıklayıcı mesaj görüldü. [Ödev](verification/followup-inapp-assignment.png) · [Silinmiş kayıt](verification/followup-unavailable.png) |
| Canlı FCM ve fiziksel telefon teslimatı | NOT RUN | Canlı dağıtım ve plan değişikliği yapılmadı. |

## Önceki doğrulama koşusu

Aşağıdaki sonuçlar önceki rapordan saklanmıştır. Önceki eksik veya test edilmemiş satırlar o koşunun durumunu gösterir.

Ekran görüntüleri test sırasındaki Android ekranlarını gösterir. Bazı görüntüler İngilizce etiketler ve dar ekran düzeltmeleri öncesindeki gözlemleri içerir.

## Derleme ve test çalıştırıcıları

| Kontrol | Sonuç | Kanıt |
| --- | --- | --- |
| `clean assembleDebug` | PASS | Son standart debug derlemesi başarılı. [Gradle çıktısı](verification/gradle.txt) |
| `testDebugUnitTest` | PASS | 6 test, 0 hata, 0 başarısızlık. [Gradle çıktısı](verification/gradle.txt) |
| `lintDebug` | PASS | Debug ağ yapılandırmasındaki `includeSubdomains` lint hatası düzeltildi. Son koşu başarılı. [Gradle çıktısı](verification/gradle.txt) |
| `installDebug` | PASS | Gradle, test emülatörüne bir APK kurdu. [Gradle çıktısı](verification/gradle.txt) |
| `connectedDebugAndroidTest` | FAIL | Gradle emülatör konsolu yetkilendirme hatası verdi. [Gradle çıktısı](verification/gradle.txt) |
| Doğrudan Android instrumentation | PASS | Son APK ve test APK'sı ADB ile kuruldu. `am instrument -w` ile 2 test geçti. [Android çıktısı](verification/android-instrumentation-final.txt) |
| Firestore emülatör entegrasyonu | PASS | Gerçek Firestore emülatöründe kurallar ve kayıtlar denendi. Cloud Function işleyicisi doğrudan çağrıldı ve FCM istemcisi taklit edildi. [Test çıktısı](verification/firestore-tests.txt) |

## Uygulama senaryoları

| Özellik | Uygulama | Test | Yöntem, kanıt ve kalan iş |
| --- | --- | --- | --- |
| APK açılışı ve öğretmen girişi | IMPLEMENTED | PASS | Android emülatöründe yerel Auth hesabıyla giriş ve Teacher Home. [Ekran görüntüsü](verification/teacher-home.png) |
| Ders oluşturma | IMPLEMENTED | PASS | Öğretmen arayüzünde öğrenci kaydedildi ve ders kaydedildi. Ekranda kayıt ve ders görüldü. `SchoolLessonsActivity.kt`, `LessonSync.kt`. [Ekran görüntüsü](verification/teacher-lesson.png) |
| Ders düzenleme ve silme | IMPLEMENTED | PASS | Ayrı test dersi Android'de oluşturuldu, odası B201'den B202'ye değiştirildi ve kayıt silindi. Asıl test dersi ekranda kaldı. `SchoolLessonsActivity.kt`. [Düzenleme](verification/teacher-lesson-edited.png) · [Düzenleme ve silme çıktısı](verification/lesson-edit-delete.txt) |
| Öğretmen düzeyinde öğrenci kaydı | IMPLEMENTED | PASS | Öğretmen ekranında UID eklendi. Firestore testinde eşzamanlı iki bağlantı, yetki ve tek taraflı yazmanın reddi doğrulandı. Kayıt öğretmenin tüm derslerine erişim verir. `Coursework.kt`, `firestore.rules`. [Test çıktısı](verification/firestore-tests.txt) |
| Ders başına ayrı öğrenci atama | MISSING | NOT RUN | Ders erişimi öğretmen kaydına bağlı. Ödev ve sınavlarda öğrenci seçimi ayrı tutuluyor. `Coursework.kt`, `firestore.rules` |
| Gerçek Assignment ve Exam | IMPLEMENTED | PASS | Öğretmen Android ekranından iki ayrı kayıt oluşturuldu. Öğrencinin Tasks ekranında iki başlık ve ders bağlantısı görüldü. Firestore filtreli öğrenci sorgusu ve hedeflenmeyen öğrenciye erişim reddi kontrol edildi. `Coursework.kt`, `firestore.rules`. [Ekran görüntüsü](verification/student-coursework.png) · [Firestore kayıtları](verification/firestore-device-records.txt) |
| Öğrenci girişi ve kendisine atanan ders | IMPLEMENTED | PASS | Aynı Android emülatöründe farklı yerel hesabın oturumu açıldı. Home, Tasks ve Notifications gezildi. My lessons ekranında öğretmenin oluşturduğu kayıt görüldü. `MainActivity.kt`, `LessonSync.kt`. [Öğrenci ana ekranı](verification/student-home.png) · [Atanan ders](verification/student-lesson.png) |
| Öğrencinin öğretmen yetkisi kullanımı | IMPLEMENTED | PASS | Firestore öğrenci ders, rol, ödev ve duyuru yazma isteklerini reddetti. Yönetim ekranı yönlendirmesinin ayrıca cihazda denenmesi gerekir. `AccountSession.kt`, `firestore.rules`. [Test çıktısı](verification/firestore-tests.txt) |
| Duyuru taslağı, hedefleme, önizleme ve öğrenci detayı | IMPLEMENTED | PASS | Öğretmen Android ekranından öğrenci seçildi, taslak açılıp gönderildi. Yerel işleyici doğrudan çağrıldı ve öğrenci Android ekranında bildirim ile detay görüldü. Okundu ve okunmadı düğmeleri denendi. Kurallarda başka öğretmen erişimi ve tekrar teslim kontrol edildi. `AnnouncementViews.kt`, `functions/index.js`. [Önizleme](verification/teacher-preview.png) · [Öğrenci gelen kutusu](verification/student-notifications.png) · [Detay](verification/student-announcement-detail.png) · [Test çıktısı](verification/firestore-tests.txt) |
| Teacher Notifications Draft, Pending ve Partial | IMPLEMENTED | PASS | Android'de gönderim öncesi Draft, gönderim sonrası Pending ve yerel işleyici sonrasında bir gelen kutusu ile sıfır FCM kabulü gösteren Partial gözlendi. `AnnouncementStore.kt`, `AnnouncementViews.kt`. [Gönderim sonucu](verification/teacher-partial.png) |
| Teacher Notifications geçmişinin korunması | IMPLEMENTED | PASS | Öğrenci hesabına geçilip öğretmen hesabına dönüldüğünde geçmişteki aynı gönderim tekrar açıldı. `AnnouncementStore.kt`. [Geçmiş](verification/teacher-history-reopened.png) |
| Teacher Notifications Sent ve Failed | IMPLEMENTED | NOT RUN | Sent ve Failed cihazda görüntülenmeli. `AnnouncementStore.kt`, `AnnouncementViews.kt` |
| Firestore → Functions otomatik tetikleyicisi | IMPLEMENTED | PASS | İlk koşuda işleyici doğrudan çağrıldı. Ayrı `demo-studybuddy-events` emülatöründe bölge parametresi yerel olarak verilince `queued` güncellemesi otomatik tetiklendi. Gelen kutusunda bir kayıt ve sıfır FCM kabulü doğrulandı. `firebase.json`, `functions/index.js`. [Otomatik tetikleyici çıktısı](verification/functions-trigger.txt) |
| Duyurudan ders, ödev veya sınav detayına bağlantı | MISSING | NOT RUN | Duyuru detayı ayrı ekranda mevcut. Ders bağlantısı Tasks içindeki ödev/sınav kartında mevcut. Duyuru kaydına bu bağlantılar eklenmeli. `PushInboxActivity.kt`, `Coursework.kt` |
| Gerçek FCM, token yenileme, hesap geçişi, ön/arka plan, bildirime dokunma | IMPLEMENTED | BLOCKED | Son Function ve kurallar canlıya dağıtılmadı. FCM taklidi, cihaz teslimatı kanıtı vermez. `DeviceRegistration.kt`, `StudyBuddyMessagingService.kt`, `functions/index.js` |
| Duyuru hatırlatması kaydetme, düzenleme ve iptal | IMPLEMENTED | PASS | Öğrenci detayından hatırlatma kaydedildi, sonrasında zamanı değiştirildi ve ayrı koşuda iptal edildi. Yerel kayıt, iptal sonrasında boştu. `AnnouncementNotifications.kt`. [Kaydetme](verification/announcement-reminder-saved.png) · [İptal](verification/announcement-reminder-canceled.png) · [Kayıt değişimi](verification/announcement-cancellation.txt) |
| Kişisel görev oluşturma | IMPLEMENTED | PASS | Öğrenci Tasks ekranından görev kaydedip listede gördü. `MainActivity.kt`, `TaskStore.kt`. [Ekran görüntüsü](verification/student-personal-task.png) · [Yerel kayıt](verification/student-task.txt) |
| Kişisel göreve bağlı hatırlatma ayarlama | IMPLEMENTED | PASS | Dar ekranda kaydetme düğmesi erişilebilir olacak şekilde form diyaloga taşındı. Son APK'da kişisel görev seçildi ve Android alarm kaydı görüldü. `MainActivity.kt`, `TaskAlarmReceiver.kt`. [Kayıt](verification/task-restore.txt) |
| Duyuru alarmının zamanlı tetiklenmesi | IMPLEMENTED | PASS | Android özel erişimi test emülatöründe açıldı. Uygulama 18:18:00 TRT için kayıt oluşturdu ve bildirim 18:18:02 TRT'de aktif kayıtlarda görüldü. Sistem paneli ekran görüntüsünde de yer aldı. `AnnouncementNotifications.kt`. [Cihaz saati ve bildirim kaydı](verification/announcement-alarm.txt) · [Sistem paneli](verification/timer-system-notification.png) |
| Kişisel görev alarmını saat değişiklikleri ve reboot sonrasında geri yükleme | IMPLEMENTED | PASS | Emülatörde saat dilimi GMT'den Europe/Istanbul'a alındı ve saat ilerletildi. Alarmın zaman damgası aynı kaldı. Android açılış yayını işlendikten sonra alıcı aynı zaman damgasını yeniden planladı. `TaskAlarmReceiver.kt`, `NotificationActionReceiver.kt`. [Önce ve sonra Android kayıtları](verification/task-restore.txt) |
| Kişisel görev alarmının zamanında tetiklenmesi | IMPLEMENTED | PASS | Önceden kayıtlı görev alarmı yaklaşık bir dakika sonrasına, 18:44:00 TRT'ye taşındı. İlk kontrolde 18:44:03 TRT'de tek aktif Android bildirimi vardı. Tetiklenen alarmın yerel kaydı silindi. `TaskAlarmReceiver.kt`, `NotificationActionReceiver.kt`. [Zaman kaydı](verification/task-alarm.txt) · [Sistem paneli](verification/task-alarm-fired.png) |
| Kişisel görev hatırlatmasını iptal etme | IMPLEMENTED | PASS | Yeni bir görev alarmı kaydedildi. Arayüzden iptal edilince aynı görev için saklanan alarm kaydı kaldırıldı. `MainActivity.kt`, `NotificationActionReceiver.kt`. [İptal ekranı](verification/task-reminder-canceled.png) · [Kayıt kontrolü](verification/task-cancel.txt) |
| İngilizce metinler | IMPLEMENTED | PASS | Giriş etiketi, ders durumları, kronometre ve bildirim metinleri İngilizceye alındı. 320 dp ekranda Exam seçeneği ikinci satıra geçti. `SchoolLesson.kt`, `AnnouncementViews.kt`, `LessonActivity.kt`, `NotificationActionReceiver.kt`. [Yerleşim](verification/teacher-composer-final.png) |
| Tüm ekranların sistematik yerleşim ve hata denetimi | IMPLEMENTED | NOT RUN | Ana rol ekranları gezildi. Tüm ekran boyutları, uzun içerik, çevrimdışı durum ve tüm yükleme hataları taranmadı. [Android çökme tamponu](verification/logcat-crash-check.txt) |

## Android bildirim türleri

Instrumentation, uygulama koduyla gönderilen bildirimin gerçek Android `NotificationManager.activeNotifications` koleksiyonunda göründüğünü denetledi. Bu test, bildirim panelinin görsel incelemesi ve her aksiyonun kullanıcı etkileşimi için ayrı kanıt sunmaz. İlgili dosyalar `PresentationNotificationTest.kt`, `PresentationDemo.kt`, `NotificationDemo.kt`, `NotificationActionReceiver.kt` ve `StudySessionService.kt`.

| Tür | Uygulama | Test | Kanıt veya kalan iş |
| --- | --- | --- | --- |
| Basic | IMPLEMENTED | PASS | Uygulama düğmesi ve Android panelinde başlık. [Panel](verification/demo-basic.png) |
| Local Notification | IMPLEMENTED | PASS | Android panelinde zamanlanmış duyuru hatırlatması ve anında gönderilen kişisel görev hatırlatmaları görüldü. [Alarm kaydı](verification/announcement-alarm.txt) · [Sistem paneli](verification/grouped-reminders.png) |
| Push / FCM | IMPLEMENTED | BLOCKED | Canlı Firebase işlevi ve cihaz teslimatı gerekir. |
| Heads-up | IMPLEMENTED | PASS | Bir kişisel görev için gönderim düğmesine basıldı. Uygulama ön plandayken bildirim ekranın üstünde başlık ve iki aksiyonla açıldı. [Heads-up görüntüsü](verification/heads-up-observation.png) |
| Ongoing | IMPLEMENTED | PASS | Kronometre arka plandayken Android panelinde çalışma bildirimi görüldü. [Sistem paneli](verification/timer-system-notification.png) |
| Foreground Service | IMPLEMENTED | PASS | Start, Pause, Resume ve Stop uygulamada çalıştırıldı. Android Home sonrasında servis ve bildirim aktifti. Stop sonrasında servis ve bildirim kaydı kaldırıldı. [Servis kaydı](verification/timer.txt) · [Durdurulmuş zamanlayıcı](verification/timer-stopped.png) |
| BigTextStyle | IMPLEMENTED | PASS | Görev hatırlatmasının genişletilmiş metni Android panelinde görüldü. [Sistem paneli](verification/grouped-reminders.png) |
| BigPictureStyle | IMPLEMENTED | PASS | Uygulama düğmesi ve Android panelinde bildirim kaydı. Genişletilmiş resim ayrıca incelenmeli. [Panel](verification/demo-big-picture.png) |
| InboxStyle | IMPLEMENTED | PASS | Grup özeti Android'de `Notification$InboxStyle` şablonu ve üç metin satırı ile kaydedildi. [Android kaydı](verification/inbox-style.txt) |
| Grouped Notification | IMPLEMENTED | PASS | Uygulama düğmesiyle üç görev bildirimi gönderildi. Android aynı grup anahtarını taşıyan üç kaydı gösterdi. [Android kayıtları](verification/grouped-reminders.txt) |
| Group Summary | IMPLEMENTED | PASS | Android `GROUP_SUMMARY` kaydını oluşturdu. Özetin son çocuk bildirimiyle kaldırılması ayrı denenmeli. [Android kayıtları](verification/grouped-reminders.txt) |
| Action Buttons | IMPLEMENTED | PASS | Sistem panelinde erteleme ve tamamlandı düğmelerine basıldı. Erteleme için zaman kaydı oluştu ve tamamlanan görevin `done` alanı güncellendi. 10 dakika sonunda yeniden tetikleme beklenmedi. [Ekran görüntüsü](verification/task-snoozed.png) · [Cihaz verisi](verification/task-action-results.txt) |
| Direct Reply | IMPLEMENTED | PASS | Uygulama düğmesinden demo açıldı. Android panelindeki yanıt alanına metin girilip gönderildi. Alıcı, girilen metni yeni sistem bildiriminde gösterdi. [Yanıt kanıtı](verification/direct-reply-received.png) |
| RemoteViews | IMPLEMENTED | PASS | Custom layout düğmesiyle Android panelinde bildirim görüldü. Genişletilmiş yerleşim ayrıca incelenmeli. [Panel](verification/demo-custom-layout.png) |
| Progress | IMPLEMENTED | PASS | Düğmenin ardından Android panelinde 5 bölümden 3'ünün tamamlandığı örnek metin görüldü. [Panel](verification/demo-progress.png) |
| MediaStyle | IMPLEMENTED | PASS | Düğmenin ardından Android panelinde ses oynatmayan yerleşim demosu görüldü. Gerçek medya oturumu MISSING. [Panel](verification/demo-media-style.png) |
| CallStyle | IMPLEMENTED | BLOCKED | Uygulamadaki Call style düğmesine basıldı. Android gönderimi reddetti ve uygulama uygun çağrı oturumu gerektiğini gösterdi. Gerçek çağrı altyapısı MISSING. [Cihaz geri bildirimi](verification/call-style-feedback.png) · [Android CallStyle belgeleri](https://developer.android.com/develop/ui/compose/notifications/call-style) |

## Canlı Firebase ve Android adımları

Canlı ortamda Email/Password sağlayıcısını, ayrı Teacher ve Student test kullanıcılarını, rol belgelerini, FCM HTTP v1 API'sini ve çalışma zamanı servis hesabının izinlerini kontrol et. Firestore kuralları ile `deliverAnnouncement` işlevinin dağıtımı için proje sahibi onayı gerekli. Functions dağıtımı için Firebase Blaze gerekir. Dağıtım sonrası iki test hesabıyla ön plan, arka plan, sistem paneli, bildirime dokunma ve FCM kabulünü ayrı ayrı izle. [Firebase dağıtım belgeleri](https://firebase.google.com/docs/functions/get-started)

Android 14 ve sonrasında tam alarm özel erişimi yeni kurulumlarda varsayılan olarak kapalı olabilir. Yaklaşık alarm gecikebilir. Bildirim teslimini seçilen saniyeye kadar garanti eden bir cihaz testi yapılmadı. [Android tam alarm belgeleri](https://developer.android.com/about/versions/14/changes/schedule-exact-alarms)

</details>

</details>

</details>

</details>

</details>
