param([switch]$InstallApk)
$ErrorActionPreference='Stop'
Set-Location -LiteralPath $PSScriptRoot
$sdk=Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$adb=Join-Path $sdk 'platform-tools\adb.exe'
$emu=Join-Path $sdk 'emulator\emulator.exe'
$scrcpy=Join-Path $PSScriptRoot '.local-tools\scrcpy-win64-v5.0.1\scrcpy.exe'
if(-not(Test-Path -LiteralPath $scrcpy)){throw 'Install the official scrcpy v5.0.1 Windows release into .local-tools first. See TWO_DEVICE_DEMO_TR.md.'}
$env:ADB=$adb
$targets=@(@{Name='StudyBuddyTeacherDemo';Port=5556;Title='StudyBuddy-Teacher';X=80},@{Name='StudyBuddyStudentDemo';Port=5558;Title='StudyBuddy-Student';X=600})
foreach($t in $targets){
 $serial='emulator-'+$t.Port
 if(-not((& $adb devices) -match "^$serial\s")){
  $launchArguments='-avd '+$t.Name+' -port '+$t.Port+' -no-snapshot-load -no-snapshot-save -timezone Europe/Istanbul -memory 2048 -cores 2 -gpu swiftshader -feature -Vulkan -no-window -no-metrics'
  Start-Process -FilePath $emu -ArgumentList $launchArguments -WindowStyle Hidden
 }
}
foreach($t in $targets){
 $serial='emulator-'+$t.Port
 $deadline=[DateTime]::UtcNow.AddMinutes(5)
 do{$boot=& $adb -s $serial shell getprop sys.boot_completed 2>$null;if($boot -eq '1'){break};Start-Sleep -Seconds 2}while([DateTime]::UtcNow -lt $deadline)
 if($boot -ne '1'){throw ($serial+' did not finish booting.')}
 $avd=(& $adb -s $serial emu avd name)[0]
 if($avd -ne $t.Name){throw ('Port '+$t.Port+' belongs to '+$avd+'. Close that device first; no data will be erased.')}
 & $adb -s $serial shell settings put global auto_time 1
 & $adb -s $serial shell settings put global auto_time_zone 0
 & $adb -s $serial shell cmd alarm set-timezone Europe/Istanbul
 & $adb -s $serial shell settings put system time_12_24 24
 if($InstallApk){& $adb -s $serial install -r app/build/outputs/apk/debug/app-debug.apk;if($LASTEXITCODE -ne 0){throw 'APK install failed'}}
 & $adb -s $serial shell input keyevent 224
 & $adb -s $serial shell am start -W -n com.studybuddy.app/.MainActivity
 if(-not(Get-Process scrcpy -ErrorAction SilentlyContinue | Where-Object MainWindowTitle -EQ $t.Title)){
  $launchArguments='--serial='+$serial+' --window-title='+$t.Title+' --window-x='+$t.X+' --window-y=70 --window-width=390 --window-height=780 --max-size=1024 --max-fps=15 --video-bit-rate=2M --no-audio --no-clipboard-autosync --stay-awake'
  Start-Process -FilePath $scrcpy -ArgumentList $launchArguments -WindowStyle Normal
 }
 Write-Host ($t.Title+': '+(& $adb -s $serial shell date '+%Y-%m-%dT%H:%M:%S%z'))
}
Write-Host 'Teacher left, student right. Keep Start-FreeSender.cmd running for notifications.'