StudyBuddy iki cihazlı bildirim testi

İki emülatörü aç ve Android'in açılmasını bekle. İkisinde de canlı Firebase
kullanan StudyBuddy debug APK'sı kurulu olmalı. Başlatıcı, yerel
.local-tools/e2e-devices.json dosyasındaki teacherAvd ve studentAvd adlarını
ADB'nin güncel seri numaralarıyla eşleştirir. Yerel dosya yoksa
StudyBuddyTeacherDemo ve StudyBuddyStudentDemo adlarını arar.

Eşleşmeyi kalıcı yapmak için emulator -list-avds çıktısındaki AVD adlarını
.local-tools/e2e-devices.json dosyasına aşağıdaki alanlarla yaz.

  {
    "teacherAvd": "OgretmenAvdAdi",
    "studentAvd": "OgrenciAvdAdi"
  }

Farklı bir çift kullanmak için adb devices çıktısındaki seri numaralarını
aşağıdaki komutta öğretmen ve öğrenci rollerine göre ver.

  .\Otomatik-Testi-Baslat.cmd -TeacherSerial OGRETMEN_SERISI -StudentSerial OGRENCI_SERISI

Her koşunun devices.json dosyasında kullanılan AVD adları ve seri numaraları
bulunur. Başlatıcı test sırasında mevcut APK'yı kullanır.

Proje kökündeki Otomatik-Testi-Baslat.cmd dosyasına çift tıkla veya
Android Studio'da StudyBuddy - Notification E2E ayarını çalıştır.
PowerShell alternatifi .\Run-TwoDeviceTests.ps1 komutudur.
Yalnızca bağlantı kontrolü için -CheckDevicesOnly kullan.

Varsayılan demo hesapları teacher@test.com ve student2@test.com'dur.
Başlatıcı, varsa STUDYBUDDY_TEST_PASSWORD ortam değişkenini veya bu
Windows kullanıcısının DPAPI ile şifrelediği .local-tools/e2e-password.dpapi
dosyasını okur. Bu bilgiler yoksa parolayı gizli istemden alır. Başka demo
hesapları için PowerShell başlatıcısına -TeacherEmail ve -StudentEmail ver.

Varsayılan hesaplar için şifreli dosyayı proje kökünde Windows PowerShell
ile oluşturabilirsin. Bu dosya Git tarafından yok sayılır.

  New-Item -ItemType Directory -Force .local-tools | Out-Null
  $secret = Read-Host 'Demo account password' -AsSecureString
  try { ConvertFrom-SecureString $secret | Set-Content .local-tools/e2e-password.dpapi -Encoding Ascii } finally { $secret.Dispose() }
Öğrenci, Database Systems ve Mobile Programming derslerine atanmış olmalı.
Test koşuları bu iki dersi sırayla kullanır.

Her koşuda öğretmen ekranından bir duyuru gönderilir. Öğrenci gerçek Android
bildirim panelinde duyuruyu görür ve dokunarak başlık ile metni doğrular.
İkinci test aynı karttan Direct Reply gönderir ve doğru duyuru başlığının
altında tam cevabı öğretmenin Student replies ekranında arar.

JUnit XML, verification/e2e-reports dizinine yazılır. Ekran görüntüleri
ve senaryo kanıtları verification/e2e-<tarih-saat> dizinine yazılır.
Başlatıcı her koşunun tam yollarını yazdırır ve pytest çıkış kodunu döndürür.

İlk kurulum için Node.js, npm, Python, Android SDK ve Android Studio JBR gerekir.
Proje kökünden bu PowerShell komutlarını çalıştır.

  npm.cmd install --prefix .local-tools/appium appium@4.0.2
  $env:APPIUM_HOME = Join-Path (Get-Location) '.local-tools/appium-home'
  .\.local-tools\appium\node_modules\.bin\appium.cmd driver install uiautomator2@9.2.0
  .\.local-tools\appium\node_modules\.bin\appium.cmd driver list --installed
  .\.local-tools\appium\node_modules\.bin\appium.cmd driver doctor uiautomator2
  python -m venv .local-tools/e2e-python
  .\.local-tools\e2e-python\Scripts\python.exe -m pip install -r tests/e2e/requirements.txt

APK'yı Android Studio ile veya .\gradlew.bat :app:assembleDebug komutuyla
derle. Gerçek teslimat için app/google-services.json yapılandırması, cihaz
interneti ve proje için dağıtılmış bildirim servisi gerekir.
