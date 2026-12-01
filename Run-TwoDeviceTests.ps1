param(
 [string]$TeacherSerial='',
 [string]$StudentSerial='',
 [string]$TeacherEmail='teacher@test.com',
 [string]$StudentEmail='student2@test.com',
 [switch]$CheckDevicesOnly
)
$ErrorActionPreference='Stop'
Set-Location -LiteralPath $PSScriptRoot
$env:ANDROID_HOME=Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'
$env:APPIUM_HOME=Join-Path $PSScriptRoot '.local-tools\appium-home'
$adb=Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
$python=Join-Path $PSScriptRoot '.local-tools\e2e-python\Scripts\python.exe'
$node=Join-Path $env:LOCALAPPDATA 'Author Software\nvm\installs\v22.23.3\node.exe'
if(-not(Test-Path -LiteralPath $node)){$node=(Get-Command node -ErrorAction Stop).Source}
$appium=Join-Path $PSScriptRoot '.local-tools\appium\node_modules\appium\build\lib\main.js'
if(-not(Test-Path -LiteralPath $python) -or -not(Test-Path -LiteralPath $appium)){throw 'Test tools missing. Install Appium, UiAutomator2 and tests/e2e/requirements.txt into the local tool folders.'}
$devices=@{}
$connected=@(& $adb devices)
foreach($line in $connected){
 if($line -match '^(emulator-\d+)\s+device\s*$'){
  $serial=$Matches[1]
  $avdLines=@(& $adb -s $serial emu avd name)
  if($LASTEXITCODE -ne 0){continue}
  $avd=($avdLines | Where-Object { $_ -and $_ -ne 'OK' } | Select-Object -First 1).Trim()
  if($devices.ContainsKey($avd)){throw "More than one emulator has the name $avd. Close the duplicate."}
  $devices[$avd]=$serial
 }
}
if(-not $TeacherSerial){$TeacherSerial=$devices['StudyBuddyTeacherDemo']}
if(-not $StudentSerial){$StudentSerial=$devices['StudyBuddyStudentDemo']}
if(-not $TeacherSerial -or -not $StudentSerial){throw 'Open both StudyBuddyTeacherDemo and StudyBuddyStudentDemo in Device Manager, then retry.'}
foreach($serial in @($TeacherSerial,$StudentSerial)){
 if(-not($connected -match ('^'+[regex]::Escape($serial)+'\s+device\s*$'))){throw "Device is not connected: $serial"}
 $boot=& $adb -s $serial shell getprop sys.boot_completed
 if($LASTEXITCODE -ne 0 -or "$boot".Trim() -ne '1'){throw "Wait until Android finishes booting: $serial"}
}
if($TeacherSerial -eq $StudentSerial){throw 'Teacher and student require two different devices.'}
if($devices['StudyBuddyTeacherDemo'] -ne $TeacherSerial -or $devices['StudyBuddyStudentDemo'] -ne $StudentSerial){throw 'Use the dedicated StudyBuddyTeacherDemo and StudyBuddyStudentDemo AVDs.'}
Write-Host "Teacher: $TeacherSerial | Student: $StudentSerial"
if($CheckDevicesOnly){Write-Host 'Device checks passed.'; exit 0}
$serverProcess=$null
$savedPassword=$env:STUDYBUDDY_TEST_PASSWORD
$savedAppiumUrl=$env:APPIUM_URL
$testMutex=[System.Threading.Mutex]::new($false,'Local\StudyBuddy.NotificationE2E')
$ownsMutex=$false
try{
 try{$ownsMutex=$testMutex.WaitOne(0)}catch [System.Threading.AbandonedMutexException]{$ownsMutex=$true}
 if(-not $ownsMutex){throw 'Another StudyBuddy automatic test is running. Wait for it to finish before starting again.'}
 # Use a fresh owned server for every run. Old sessions must never kill new instrumentation.
 $portProbe=[System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback,0)
 $portProbe.Start()
 $appiumPort=$portProbe.LocalEndpoint.Port
 $portProbe.Stop()
 $env:APPIUM_URL="http://127.0.0.1:$appiumPort"
 $serverLog='.local-tools/appium/server-'+(Get-Date -Format yyyyMMdd-HHmmss)+'.log'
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
  $secret=Read-Host 'Demo account password (not saved)' -AsSecureString
  $env:STUDYBUDDY_TEST_PASSWORD=[System.Net.NetworkCredential]::new('',$secret).Password
 }
 New-Item -ItemType Directory -Force verification/e2e-reports | Out-Null
 $report='verification/e2e-reports/results-'+(Get-Date -Format yyyyMMdd-HHmmss)+'.xml'
 & $python -m pytest tests/e2e/test_two_device_e2e.py -v -s --tb=short "--junitxml=$report" -p no:cacheprovider
 $result=$LASTEXITCODE
 Write-Host "Report: $report | Screenshots: verification/e2e-*/"
}finally{
 $env:STUDYBUDDY_TEST_PASSWORD=$savedPassword
 $env:APPIUM_URL=$savedAppiumUrl
 if($serverProcess -and -not $serverProcess.HasExited){Stop-Process -Id $serverProcess.Id}
 if($ownsMutex){$testMutex.ReleaseMutex()}
 $testMutex.Dispose()
}
exit $result
