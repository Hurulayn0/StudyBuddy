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
try{
 try{$status=Invoke-RestMethod 'http://127.0.0.1:4723/status' -TimeoutSec 3}catch{$status=$null}
 if(-not $status.value.ready){
  $serverProcess=Start-Process -FilePath $node -ArgumentList "`"$appium`" --address 127.0.0.1 --port 4723 --log .local-tools/appium/server.log --log-level warn" -WindowStyle Hidden -PassThru
  $ready=$false
  for($i=0;$i -lt 30;$i++){
   Start-Sleep -Seconds 1
   try{if((Invoke-RestMethod 'http://127.0.0.1:4723/status' -TimeoutSec 2).value.ready){$ready=$true;break}}catch{}
  }
  if(-not $ready){throw 'Appium did not start. See .local-tools/appium/server.log'}
 }
 $env:TEACHER_SERIAL=$TeacherSerial;$env:STUDENT_SERIAL=$StudentSerial
 $env:TEACHER_EMAIL=$TeacherEmail;$env:STUDENT_EMAIL=$StudentEmail
 if(-not $env:STUDYBUDDY_TEST_PASSWORD){
  $secret=Read-Host 'Demo account password (not saved)' -AsSecureString
  $env:STUDYBUDDY_TEST_PASSWORD=[System.Net.NetworkCredential]::new('',$secret).Password
 }
 New-Item -ItemType Directory -Force verification/e2e-reports | Out-Null
 $report='verification/e2e-reports/results-'+(Get-Date -Format yyyyMMdd-HHmmss)+'.xml'
 & $python -m pytest tests/e2e/test_two_device_e2e.py -v --tb=short "--junitxml=$report" -p no:cacheprovider
 $result=$LASTEXITCODE
 Write-Host "Report: $report | Screenshots: verification/e2e-*/"
}finally{
 $env:STUDYBUDDY_TEST_PASSWORD=$savedPassword
 if($serverProcess -and -not $serverProcess.HasExited){Stop-Process -Id $serverProcess.Id}
}
exit $result
