# Güncel karar: ücretsiz Spark kurulumu

Kullanıcı ücretli planı reddetti; bilgisayarda çalışan göndericiyi ve yalnız ücretsiz Firestore kuralları/indeks yayımını açıkça onayladı. Dağıtım tamamlandı, indeks READY ve billingEnabled=false doğrulandı. Cloud Functions yayımlanmadı. Güncel kullanım FREE_SETUP_TR.md ve FinalVerificationReport.md içinde. Aşağıdaki ücretli öneri tarihsel olarak korunur ve uygulanmayacaktır.

<details><summary>Önceki ücretli dağıtım önerisi</summary>

# StudyBuddy canlı dağıtım incelemesi

Hedef yalnız `studybuddy-78253` (703399211475). Firestore `(default)` konumu `nam5`; planlanan Function bölgesi `us-central1`.

## Hazırlanan değişiklikler

- Firestore kuralları: repodaki öğretmen/öğrenci ve ders üyeliği kuralları. Belge verisi silinmez; eski üyelik listesi olmayan dersler öğrenciye kapalı kalır.
- İndeks: `coursework` için `lessonId ASCENDING` + `students CONTAINS`. Canlı projede şu an özel indeks bulunmadı.
- Function: `deliverAnnouncement`, `users/{teacherUid}/announcements/{announcementId}` güncelleme tetikleyicisi. Node 22, firebase-admin 14.5.1, firebase-functions 7.4.0.
- Kaynak sınırları: minimum 0, maksimum 1 örnek, eşzamanlılık 10, bellek 256 MiB, zaman aşımı 540 saniye. Bu ayarlar bir harcama üst sınırı garantisi değildir.
- Backend emülatör testleri güncel SDK ile geçti. npm audit: 0 açık.

## Canlı durum

Salt okunur Google API kontrolü: faturalandırma kapalı (`billingEnabled=false`), Cloud Functions API kapalı. Email/password Auth ve FCM API açık. Mevcut Firestore kuralları 21 Kasım tarihli; kaynakları yayımlamadan önce karşılaştırılacak/yedeklenecek.

[Salt okunur kanıt](verification/completion-cloud-readiness.json).

## Onay gerektiren işlem

Otomatik öğretmen → öğrenci gönderimi için Cloud Functions kullanımı bu mimaride Blaze planına geçiş ve etkin faturalandırma gerektirir. Önceki devam talimatı ücretli plan ve canlı deployment için proje sahibinin açık onayını istiyordu. Bu onay henüz alınmadı. Faturalandırma hesabı/kart bilgileri yalnız Google arayüzünde girilmelidir.

Onay sonrası uygulanacak dağıtım kapsamı:

```powershell
firebase deploy --only "firestore:rules,firestore:indexes,functions:deliverAnnouncement" --project studybuddy-78253
```

Dağıtım, gereken Cloud Functions/Cloud Build/Artifact Registry/Eventarc/Cloud Run servislerinin etkinleştirilmesini gerektirebilir. Ardından iki ayrı test hesabı ve Android cihazında gerçek FCM kabulü, cihaz teslimi, uygulama içi kayıt, ön/arka plan, izin ve bildirimden geçiş test edilecek. GitHub push bu onayın parçası değildir.

Resmî kaynak: https://firebase.google.com/docs/functions/get-started
Gerçek FCM taşıma testi başarılı; mevcut kurallar yalnız kullanıcı kök belgesini okumaya izin verdiğinden otomatik cihaz kaydı ve inbox yükleme başarısız. Eski kurallar verification/completion-existing-live-firestore.rules dosyasına yedeklendi. Geçici test hesapları/belgeleri temizlendi. Ayrıntılar FinalVerificationReport.md içinde.

</details>
