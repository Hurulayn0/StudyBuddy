StudyBuddy - iki cihazda otomatik bildirim testi

Araclar: Appium 4.0.2, UiAutomator2 10.4.1, Python, pytest.
Gercek Firebase/Cloudflare/FCM akisina dokunmadan uygulama ekranlarini kullanir.
Sahte bildirim uretmez, Firebase Admin ile bildirim veya cevap eklemez.

Cift tiklayarak: proje kokundeki Otomatik-Testi-Baslat.cmd dosyasini ac.
Alternatif olarak PowerShell terminalinden:
  .\Run-TwoDeviceTests.ps1

Iki demo emulatoru tamamen acik olmali:
  Teacher: StudyBuddyTeacherDemo
  Student: StudyBuddyStudentDemo
Cihaz numaralari adlara gore otomatik bulunur; sabit port gerekmez.
Yalnizca cihaz kontrolu: .\Run-TwoDeviceTests.ps1 -CheckDevicesOnly
Hesaplar teacher@test.com ve student2@test.com; parola gizli istenir ve dosyaya kaydedilmez.
Ogrenci ogretmenin en az bir dersine kayitli olmali; iki cihazda internet olmali.
Test sirasinda cihazlara elle dokunma. Her cihazda ayri Appium oturumu acilir.

Senaryo 1: Ogretmen formundan duyuru olusturur, yalnizca hedef ogrenciyi secer,
Send Now'a basar. Ogrenciyi arka planda tutar, Android panelinde benzersiz
basligi bekler. Bildirime dokunup baslik ve aciklamanin dogru oldugunu kontrol eder.

Senaryo 2: Yeni duyuru gonderir. Ogrenci Android bildirimindeki Reply ile
benzersiz cevap yazar. Ogretmende Student replies icinde ayni duyurunun altinda
ayni cevabin gorundugunu dogrular.

Sonuclar: verification/e2e-reports/results-*.xml (JUnit PASS/FAIL)
Kanitlar: verification/e2e-YYYYMMDD-HHMMSS/ (PNG, UI XML ve senaryo JSON)
Hata durumunda cihaz ekranlari da kaydedilir. Zaman asimi basari sayilmaz.
Her kosu E2E Delivery / E2E Reply baslikli iki gercek test duyurusu olusturur.
Bu kayitlar inceleme icin korunur; baska ders, gorev veya duyurular silinmez.
Uygulama kaynak kodu, Firebase kurallari ve Worker dagitimi degistirilmez.

Araclar yeni bir bilgisayarda yerel olarak kurulmalidir:
  Node 22.23.3 ve Python 3.12, Android SDK, Android Studio JBR
  npm install --prefix .local-tools/appium appium@4.0.2
  APPIUM_HOME proje/.local-tools/appium-home olarak ayarlanir.
  .local-tools/appium/node_modules/.bin/appium driver install uiautomator2@10.4.1
  python -m venv .local-tools/e2e-python
  .local-tools/e2e-python/Scripts/python -m pip install -r tests/e2e/requirements.txt
Run-TwoDeviceTests.ps1 sunucuyu gerekirse yerel 127.0.0.1:4723'te baslatir.
