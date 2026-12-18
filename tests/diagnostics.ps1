param(
    [Parameter(Mandatory)][string]$Jdk
)
# 离线诊断测试仅需 JDK，控制流程回放另见 collector.ps1。
# All inputs are synthetic. This suite needs neither adb nor user files.
$ErrorActionPreference = 'Stop'
$src = Join-Path $PSScriptRoot '../src/local/delta/collector'
$dest = Join-Path $env:TEMP ('df-diagnostic-checks-' + [guid]::NewGuid())
New-Item -Type Directory -Path $dest | Out-Null
$classes = 'DebugStore','LogFilter','SessionFiles','IncidentArchive','IncidentPolicy'
$suites = 'DebugSessionChecks','DebugStoreChecks','IncidentChecks'
$files = @($classes | ForEach-Object { Join-Path $src "$_.java" })
$files += @($suites | ForEach-Object { Join-Path $PSScriptRoot "$_.java" })
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $dest $files
if ($LASTEXITCODE) { throw 'Diagnostic checks failed to compile' }
foreach ($name in $suites) {
    & "$Jdk/bin/java.exe" "-Djava.io.tmpdir=$dest" '-Dfile.encoding=UTF-8' -cp $dest "local.delta.collector.$name"
    if ($LASTEXITCODE) { throw "$name failed" }
}
Write-Output "Test classes: $dest"
