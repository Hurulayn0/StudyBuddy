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

Her kosuda yalnizca bir duyuru gonderilir. Database Systems / Revision Topics ve
Mobile Programming / Class Notes sirayla kullanilir ve gercek ders kaydina baglanir.
Her iki ders ogretmende bulunmali ve student2@test.com bu derslere atanmis olmalidir.
Siradaki ders verification/e2e-course-rotation.json dosyasinda yerel olarak saklanir.
Basliktaki tarih/saat eski test kayitlariyla karismasini onler; rastgele E2E metni yoktur.
Senaryo 1: Ogretmen ders notlari duyurusunu gonderir; ogrenci Android panelinde alir.
Bildirim acilip silinmez; ayni bildirim ikinci adim icin korunur.
Senaryo 2: Yeni duyuru gonderilmez. Ogrenci AYNI bildirimin Direct Reply dugmesinden
notlari aldigini belirten anlamli bir cevap yazar. Ogretmende ayni baslik altinda
tam cevap metni gorulmeden test basarili sayilmaz.

Sonuclar: verification/e2e-reports/results-*.xml (JUnit PASS/FAIL)
Kanitlar: verification/e2e-YYYYMMDD-HHMMSS/ (PNG, UI XML ve senaryo JSON)
Hata durumunda cihaz ekranlari da kaydedilir. Zaman asimi basari sayilmaz.
Her kosu bir gercek ders notlari duyurusu ve ona verilen ogrenci cevabini olusturur.
Bu kayitlar inceleme icin korunur; baska ders, gorev veya duyurular silinmez.
Uygulama kaynak kodu, Firebase kurallari ve Worker dagitimi degistirilmez.

Araclar yeni bir bilgisayarda yerel olarak kurulmalidir:
  Node 22.23.3 ve Python 3.12, Android SDK, Android Studio JBR
  npm install --prefix .local-tools/appium appium@4.0.2
  APPIUM_HOME proje/.local-tools/appium-home olarak ayarlanir.
  .local-tools/appium/node_modules/.bin/appium driver install uiautomator2@10.4.1
  python -m venv .local-tools/e2e-python
  .local-tools/e2e-python/Scripts/python -m pip install -r tests/e2e/requirements.txt
Run-TwoDeviceTests.ps1 her kosu icin yeni bir yerel Appium sunucusu acar ve sonunda kapatir.
Ayni anda iki kosu baslatilamaz. Giris alanlari yeniden bulunur ve yazilan degerler dogrulanir.
Direct Reply ve Send dugmeleri yalnizca yeni test duyurusunun karti icinden secilir.
