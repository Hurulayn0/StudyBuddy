param([string]$FirebaseCliRoot, [switch]$CheckOnly, [switch]$SyncDirectoryOnly)
$ErrorActionPreference = 'Stop'
if ($CheckOnly -and $SyncDirectoryOnly) { throw 'Choose one sender mode.' }
Set-Location -LiteralPath $PSScriptRoot
$nodeCommand = Get-Command node -ErrorAction SilentlyContinue
$senderNode = if ($nodeCommand) { $nodeCommand.Source } else {
    $nodeBase = Join-Path $env:LOCALAPPDATA 'Author Software\nvm\installs'
    Get-ChildItem -LiteralPath $nodeBase -Directory | Where-Object Name -Like 'v22.*' |
        Sort-Object Name -Descending | ForEach-Object { Join-Path $_.FullName 'node.exe' } | Select-Object -First 1
}
if (-not $senderNode -or -not (Test-Path -LiteralPath $senderNode)) { throw 'Install Node.js 22 or newer first.' }
if (-not (Test-Path -LiteralPath 'functions/node_modules/firebase-admin')) { throw 'Run npm ci in the functions folder first.' }
if (-not $FirebaseCliRoot) {
    $globalCli = Join-Path $env:APPDATA 'npm/node_modules/firebase-tools'
    if (Test-Path -LiteralPath $globalCli) { $FirebaseCliRoot = $globalCli }
    else {
        $cache = Join-Path $env:LOCALAPPDATA 'npm-cache/_npx'
        $FirebaseCliRoot = Get-ChildItem -LiteralPath $cache -Directory -ErrorAction SilentlyContinue |
          Sort-Object LastWriteTime -Descending | ForEach-Object { Join-Path $_.FullName 'node_modules/firebase-tools' } |
          Where-Object { Test-Path -LiteralPath (Join-Path $_ 'lib/auth.js') } | Select-Object -First 1
    }
}
if (-not $FirebaseCliRoot) { throw 'Install Firebase CLI and run firebase login first.' }
$env:FIREBASE_CLI_ROOT = $FirebaseCliRoot
$env:GCLOUD_PROJECT = 'studybuddy-78253'
Remove-Item Env:FIRESTORE_EMULATOR_HOST -ErrorAction SilentlyContinue
Remove-Item Env:FIREBASE_AUTH_EMULATOR_HOST -ErrorAction SilentlyContinue
Remove-Item Env:FUNCTIONS_EMULATOR -ErrorAction SilentlyContinue
Remove-Item Env:SENDER_TEACHER_UID -ErrorAction SilentlyContinue
Write-Host 'StudyBuddy FREE sender. Keep this window and the computer open. Ctrl+C stops it.'
$senderArgs = @()
if ((& $senderNode -p "process.allowedNodeEnvironmentFlags.has('--use-system-ca')") -eq 'true') {
    $senderArgs += '--use-system-ca'
}
$senderArgs += 'functions/local-sender.js'
if ($CheckOnly) { $senderArgs += '--check' }
if ($SyncDirectoryOnly) { $senderArgs += '--sync-directory' }
& $senderNode @senderArgs
if ($LASTEXITCODE -ne 0) { throw 'Sender stopped with an error. Check Firebase login and internet access.' }
