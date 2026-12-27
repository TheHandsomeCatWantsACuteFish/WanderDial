param([string]$Archive, [switch]$Live, [switch]$Backup)
$ErrorActionPreference = 'Stop'
$version = (Get-Content -LiteralPath (Join-Path $PSScriptRoot 'package.json') -Raw | ConvertFrom-Json).version
if (!$Archive) { $Archive = Join-Path $PSScriptRoot "../out/WanderDial-Windows-x64-$version.zip" }
$test = Join-Path ([IO.Path]::GetTempPath()) ("WanderDial-verify-" + [guid]::NewGuid())
Expand-Archive -LiteralPath $Archive -DestinationPath $test
$exe = Join-Path $test 'WanderDial.exe'
if ([Reflection.AssemblyName]::GetAssemblyName($exe).Version.ToString() -ne "$version.0") {
    throw 'Incorrect Windows application version'
}
foreach ($name in 'Microsoft.Web.WebView2.Core.dll','Microsoft.Web.WebView2.WinForms.dll','WebView2Loader.dll',
    'LICENSE.txt','NOTICE.txt','ui/starter.js','ui/library.js','ui/backup.js','ui/player.js','ui/sql-wasm.wasm','ui/hls.min.js') {
    if (!(Test-Path -LiteralPath (Join-Path $test $name) -PathType Leaf)) { throw "Missing file $name" }
}
$ui = Join-Path $test 'ui'
if (!(Get-Content -LiteralPath (Join-Path $ui 'index.html') -Raw -Encoding UTF8).Contains(" $version<br>")) {
    throw 'Incorrect version in Windows settings'
}
$actual = (Get-FileHash -LiteralPath (Join-Path $ui 'stations.pack')).Hash
if ($actual -ne (Get-FileHash -LiteralPath (Join-Path $PSScriptRoot '../app/src/main/assets/stations.pack')).Hash) {
    throw 'Station catalog does not match the source'
}
node (Join-Path $PSScriptRoot 'test-desktop.mjs') $ui
if ($LASTEXITCODE -ne 0) { throw 'Extracted desktop UI failed its playback tests' }
if ($Backup) {
    $process = Start-Process -FilePath $exe -ArgumentList '--backup-test' -WorkingDirectory $test -WindowStyle Hidden -Wait -PassThru
    if ($process.ExitCode -ne 0 -or !(Test-Path -LiteralPath (Join-Path $test 'backup-ok.txt'))) {
        throw "Check WebView2 backup export in $test"
    }
    Write-Output 'Native WebView2 JSON export passed'
}
if ($Live) {
    $process = Start-Process -FilePath $exe -ArgumentList '--smoke-test' -WorkingDirectory $test -WindowStyle Hidden -Wait -PassThru
    if ($process.ExitCode -ne 0 -or (Test-Path -LiteralPath (Join-Path $test 'smoke-error.txt'))) {
        throw "Windows player failed. See $test"
    }
    $log = Get-Content -LiteralPath (Join-Path $test 'smoke.txt') -Encoding UTF8
    $played = @($log | Where-Object { $_.StartsWith('{') } | ForEach-Object { $_ | ConvertFrom-Json } |
        Where-Object { $_.status -eq 'live' })
    foreach ($result in $played) { Write-Output "Live  $($result.station.name)" }
    if (!$played.Count -or !($log -match '^en WanderDial ') -or !($log -match '^zh ')) {
        throw "Check live streams and languages in $test"
    }
    $log | Where-Object { $_ -match 'GitHub|jsDelivr' }
}
Get-FileHash -LiteralPath $Archive | Format-List Hash,Path
