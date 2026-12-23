#requires -Version 7.2
param([Parameter(Mandatory)][string]$Jdk,[Parameter(Mandatory)][string]$Output)
$ErrorActionPreference='Stop'
$null=New-Item -ItemType Directory -Path $Output -Force
$s=Join-Path $PSScriptRoot '../src/local/delta/collector'
$maa=Join-Path $PSScriptRoot '../maa/com/aliothmoon/maafw/privileged'
& "$PSScriptRoot/DoubleTimeoutReplay.ps1" -Jdk $Jdk -Work $Output -Suite Root
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $Output "$maa/ServerLease.java" "$PSScriptRoot/ServerLeaseTest.java" "$s/ScreenCompat.java" "$PSScriptRoot/ScreenCompatChecks.java"
if($LASTEXITCODE){throw 'controller test compilation failed'}
foreach($name in 'com.aliothmoon.maafw.privileged.ServerLeaseTest','local.delta.collector.ScreenCompatChecks'){
    & "$Jdk/bin/java.exe" -ea -cp $Output $name
    if($LASTEXITCODE){throw $name}
}
