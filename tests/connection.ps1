param(
    [Parameter(Mandatory)][string]$Jdk,
    [string]$Work = (Join-Path $env:TEMP ('df-connection-' + [guid]::NewGuid()))
)
$ErrorActionPreference='Stop'
$src=Join-Path $PSScriptRoot '../maa/com/aliothmoon/maafw/privileged'
$null=New-Item -ItemType Directory -Force -Path $Work
Write-Host "Connection checks: $Work"
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $Work "$src/ServerLease.java" "$PSScriptRoot/ServerLeaseTest.java"
if($LASTEXITCODE){throw 'ServerLease compilation failed'}
& "$Jdk/bin/java.exe" -cp $Work com.aliothmoon.maafw.privileged.ServerLeaseTest
if($LASTEXITCODE){throw 'ServerLease checks failed'}
foreach($name in 'DoubleTimeoutReplay','CompatReplay','HandoffReplay'){
    & "$PSScriptRoot/$name.ps1" -Jdk $Jdk -Work "$Work/$name"
}
