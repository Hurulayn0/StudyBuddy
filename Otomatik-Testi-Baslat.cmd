@echo off
setlocal
chcp 65001 >nul
title StudyBuddy - Otomatik Test
cd /d "%~dp0"
echo StudyBuddy - Iki cihazda otomatik test
echo.
echo Ogretmen ve ogrenci emulatorleri acik olmalidir.
echo Test sirasinda emulatorlere dokunmayin.
echo.
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0Run-TwoDeviceTests.ps1"
set "testResult=%ERRORLEVEL%"
echo.
if "%testResult%"=="0" (
 echo BASARILI - Iki otomatik test tamamlandi.
) else (
 echo TEST TAMAMLANAMADI - Yukaridaki hata mesajini kontrol edin.
)
echo.
echo Pencereyi kapatmak icin bir tusa basin.
pause >nul
exit /b %testResult%