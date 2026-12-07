@echo off
setlocal
chcp 65001 >nul
title StudyBuddy - Otomatik Test
cd /d "%~dp0"
echo StudyBuddy - Iki cihazda otomatik test
echo.
echo Ogretmen ve ogrenci icin eslestirilen iki emulator acik olmalidir.
echo Test sirasinda emulatorlere dokunmayin.
echo.
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0Run-TwoDeviceTests.ps1" %*
set "testResult=%ERRORLEVEL%"
echo.
if "%testResult%"=="0" (
 if "%~1"=="" echo BASARILI - Bildirim gonderme ve alma testi tamamlandi.
) else (
 echo TEST TAMAMLANAMADI - Yukaridaki hata mesajini kontrol edin.
)
echo.
if "%~1"=="" (
 echo Pencereyi kapatmak icin bir tusa basin.
 pause >nul
)
exit /b %testResult%
