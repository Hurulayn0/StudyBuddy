param(
 [string]$TeacherSerial='',
 [string]$StudentSerial='',
 [string]$TeacherEmail='teacher@test.com',
 [string]$StudentEmail='student2@test.com',
 [switch]$CheckDevicesOnly
)
$ErrorActionPreference='Stop'
Set-Location -LiteralPath $PSScriptRoot
if(-not $env:ANDROID_HOME){
 $env:ANDROID_HOME=$env:ANDROID_SDK_ROOT
 if(-not $env:ANDROID_HOME){$env:ANDROID_HOME=Join-Path $env:LOCALAPPDATA 'Android\Sdk'}
}
if(-not $env:JAVA_HOME){$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'}
$env:APPIUM_HOME=Join-Path $PSScriptRoot '.local-tools\appium-home'
$adb=Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
$python=Join-Path $PSScriptRoot '.local-tools\e2e-python\Scripts\python.exe'
$appium=Join-Path $PSScriptRoot '.local-tools\appium\node_modules\appium\build\lib\main.js'
function Get-ConnectedAvds {
 $devices=@{}
 foreach($line in (& $adb devices)){
  if($line -match '^(emulator-\d+)\s+device\s*$'){
   $serial=$Matches[1]
   $avdLines=@(& $adb -s $serial emu avd name 2>$null)
   if($LASTEXITCODE -ne 0){continue}
   $avd="$($avdLines | Where-Object { $_ -and $_ -ne 'OK' } | Select-Object -First 1)".Trim()
   if($avd){$devices[$serial]=$avd}
  }
 }
 return $devices
}

function Get-SerialForAvd($Devices, [string]$Avd, [string]$Role) {
 $serials=@($Devices.Keys | Where-Object { $Devices[$_] -eq $Avd })
 if($serials.Count -ne 1){
  throw "$Role AVD '$Avd' must match exactly one connected emulator. Open that AVD or pass both serials explicitly."
 }
 return $serials[0]
}
$serverProcess=$null
$savedPassword=$env:STUDYBUDDY_TEST_PASSWORD
$savedAppiumUrl=$env:APPIUM_URL
$savedOutput=$env:STUDYBUDDY_E2E_OUTPUT
$testMutex=[System.Threading.Mutex]::new($false,'Local\StudyBuddy.NotificationE2E')
$ownsMutex=$false
try{
 try{$ownsMutex=$testMutex.WaitOne(0)}catch [System.Threading.AbandonedMutexException]{$ownsMutex=$true}
 if(-not $ownsMutex){throw 'Another StudyBuddy automatic test is running. Wait for it to finish before starting again.'}
 $devices=Get-ConnectedAvds
 if(-not $TeacherSerial -and -not $StudentSerial){
  $pairFile=Join-Path $PSScriptRoot '.local-tools\e2e-devices.json'
  if(Test-Path -LiteralPath $pairFile){
   $pair=Get-Content -LiteralPath $pairFile -Raw | ConvertFrom-Json
   if(-not $pair.teacherAvd -or -not $pair.studentAvd){throw 'The local device pairing must define teacherAvd and studentAvd.'}
  }else{
   $pair=@{teacherAvd='StudyBuddyTeacherDemo'; studentAvd='StudyBuddyStudentDemo'}
  }
  $TeacherSerial=Get-SerialForAvd $devices $pair.teacherAvd 'Teacher'
  $StudentSerial=Get-SerialForAvd $devices $pair.studentAvd 'Student'
 }
 if(-not $TeacherSerial -or -not $StudentSerial -or $TeacherSerial -eq $StudentSerial){
  throw 'Supply two distinct serials with -TeacherSerial and -StudentSerial.'
 }
 foreach($serial in @($TeacherSerial,$StudentSerial)){
  if(-not $devices.ContainsKey($serial)){throw "ADB does not report a connected emulator for $serial."}
  if((& $adb -s $serial shell getprop sys.boot_completed) -ne '1'){throw "Android is still booting on $serial."}
  if(-not ((& $adb -s $serial shell pm path com.studybuddy.app) -match '^package:')){
   throw "StudyBuddy is missing on $serial ($($devices[$serial]))."
  }
 }
 Write-Host "Teacher: $TeacherSerial ($($devices[$TeacherSerial])) | Student: $StudentSerial ($($devices[$StudentSerial]))"
 if($CheckDevicesOnly){Write-Host 'Device and APK checks passed.'; exit 0}
 $node=(Get-Command node.exe -ErrorAction Stop).Source
 if(-not(Test-Path -LiteralPath $python) -or -not(Test-Path -LiteralPath $appium)){throw 'Test tools missing. See tests/e2e/README.txt for installation.'}
 $driverList=& $node $appium driver list --installed --json
 if($LASTEXITCODE -ne 0){throw 'Appium could not list its installed drivers.'}
 $drivers=($driverList -join "`n") | ConvertFrom-Json
 if(-not $drivers.uiautomator2){throw 'Appium UiAutomator2 is missing. See tests/e2e/README.txt for installation.'}
 # Use a fresh owned server for every run. Old sessions must never kill new instrumentation.
 $portProbe=[System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback,0)
 $portProbe.Start()
 $appiumPort=$portProbe.LocalEndpoint.Port
 $portProbe.Stop()
 $env:APPIUM_URL="http://127.0.0.1:$appiumPort"
 $stamp=Get-Date -Format yyyyMMdd-HHmmss-fff
 $serverLog=".local-tools/appium/server-$stamp.log"
 $serverProcess=Start-Process -FilePath $node -ArgumentList "`"$appium`" --address 127.0.0.1 --port $appiumPort --log $serverLog --log-level warn" -WindowStyle Hidden -PassThru
 $ready=$false
 for($i=0;$i -lt 30;$i++){
  Start-Sleep -Seconds 1
  try{if((Invoke-RestMethod "$env:APPIUM_URL/status" -TimeoutSec 2).value.ready){$ready=$true;break}}catch{}
 }
 if(-not $ready){throw "Appium did not start. See $serverLog"}
 $env:TEACHER_SERIAL=$TeacherSerial;$env:STUDENT_SERIAL=$StudentSerial
 $env:TEACHER_EMAIL=$TeacherEmail;$env:STUDENT_EMAIL=$StudentEmail
 if(-not $env:STUDYBUDDY_TEST_PASSWORD){
  $passwordFile=Join-Path $PSScriptRoot '.local-tools\e2e-password.dpapi'
  if($TeacherEmail -eq 'teacher@test.com' -and $StudentEmail -eq 'student2@test.com' -and (Test-Path -LiteralPath $passwordFile)){
   $secret=Get-Content -LiteralPath $passwordFile | ConvertTo-SecureString
  }else{
   $secret=Read-Host 'Demo account password' -AsSecureString
  }
  try{$env:STUDYBUDDY_TEST_PASSWORD=[System.Net.NetworkCredential]::new('',$secret).Password}
  finally{$secret.Dispose()}
 }
 New-Item -ItemType Directory -Force verification/e2e-reports | Out-Null
 $report=Join-Path $PSScriptRoot "verification\e2e-reports\results-$stamp.xml"
 $env:STUDYBUDDY_E2E_OUTPUT=Join-Path $PSScriptRoot "verification\e2e-$stamp"
 New-Item -ItemType Directory -Force $env:STUDYBUDDY_E2E_OUTPUT | Out-Null
 [ordered]@{
  teacher=[ordered]@{serial=$TeacherSerial; avd=$devices[$TeacherSerial]}
  student=[ordered]@{serial=$StudentSerial; avd=$devices[$StudentSerial]}
 } | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $env:STUDYBUDDY_E2E_OUTPUT 'devices.json') -Encoding UTF8
 & $python -m pytest tests/e2e/test_two_device_e2e.py -v -s --tb=short "--junitxml=$report" -p no:cacheprovider
 $result=$LASTEXITCODE
 Write-Host "Report: $report"
 Write-Host "Screenshots: $env:STUDYBUDDY_E2E_OUTPUT"
}finally{
 $env:STUDYBUDDY_TEST_PASSWORD=$savedPassword
 $env:APPIUM_URL=$savedAppiumUrl
 $env:STUDYBUDDY_E2E_OUTPUT=$savedOutput
 if($serverProcess -and -not $serverProcess.HasExited){Stop-Process -Id $serverProcess.Id}
 if($ownsMutex){$testMutex.ReleaseMutex()}
 $testMutex.Dispose()
}
exit $result
