$ErrorActionPreference='Stop'
$adb=Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
foreach($target in @(@('emulator-5556','StudyBuddyTeacherDemo'),@('emulator-5558','StudyBuddyStudentDemo'))){
 $lines=& $adb -s $target[0] emu avd name 2>$null
 if($lines -and $lines[0] -eq $target[1]){& $adb -s $target[0] emu kill}
}
Write-Host 'StudyBuddy demo emulators stopped. Existing Pixel devices were not touched.'