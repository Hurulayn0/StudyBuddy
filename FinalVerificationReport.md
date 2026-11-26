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
