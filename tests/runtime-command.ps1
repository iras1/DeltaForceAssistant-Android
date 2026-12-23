#requires -Version 7.2
param([Parameter(Mandatory)][string]$Jdk,
    [string]$Work=(Join-Path $env:TEMP ('maa-command-'+[guid]::NewGuid())))
$ErrorActionPreference='Stop'
if(Test-Path -LiteralPath $Work){throw 'Use a fresh command test directory'}
$out=[io.directory]::CreateDirectory($Work).FullName
$impl=Join-Path $PSScriptRoot '../maa/com/aliothmoon/maafw/remote/internal'
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $out "$impl/BoundedCommand.java" "$PSScriptRoot/RuntimeCommandChecks.java"
if($LASTEXITCODE){throw 'Command tests did not compile'}
& "$Jdk/bin/java.exe" -ea -cp $out com.aliothmoon.maafw.remote.internal.RuntimeCommandChecks
if($LASTEXITCODE){throw 'Command tests failed'}
