#requires -Version 7.2
# Local JVM tests only. No device, accounts, game or Android services.
param(
    [Parameter(Mandatory)][string]$Jdk,
    [Parameter(Mandatory)][string]$Platform,
    [Parameter(Mandatory)][string]$KotlinCache,
    [string]$Work=(Join-Path ([IO.Path]::GetTempPath()) ('maa-check-'+[guid]::NewGuid()))
)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$compiler=& "$root/tools/Get-Kotlin.ps1" -Cache $KotlinCache -Offline
$android=Join-Path $Platform 'android.jar'
$lib="$($compiler.Stdlib);$($compiler.Coroutines)"
$source="$root/maa/com/aliothmoon/maafw"
$bridge="$root/src/local/delta/collector"
if(Test-Path -LiteralPath $Work){throw "Expected a fresh directory: $Work"}
$out=[IO.Directory]::CreateDirectory($Work).FullName
$kt=@(Get-ChildItem -LiteralPath $source -Recurse -Filter '*.kt' -File |
    Where-Object {$_.Name -notin @('ShizukuSpawner.kt','SuSpawner.kt')} |
    Sort-Object FullName | ForEach-Object FullName)
$kt+=Join-Path $PSScriptRoot 'maa/RuntimeChecks.kt'
& "$Jdk/bin/java.exe" '-Dfile.encoding=UTF-8' -cp $compiler.Classpath org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 1.8 -classpath "$lib;$android" -d $out @kt
if($LASTEXITCODE){throw 'Runtime test compilation failed'}
$java=@(Get-ChildItem -LiteralPath "$PSScriptRoot/maa" -Recurse -File -Filter '*.java' |
    Sort-Object FullName | ForEach-Object FullName)
$java+=@("$source/root/ProcessExit.java","$source/bridge/InputControlUtils.java","$source/third/wrappers/InputManager.java","$bridge/GestureData.java","$bridge/MaaInput.java","$bridge/DisplayUse.java")
& "$Jdk/bin/javac.exe" -encoding UTF-8 --release 8 -classpath "$out;$lib;$android" -d $out @java
if($LASTEXITCODE){throw 'Input test compilation failed'}
foreach($check in 'checks.RuntimeChecksKt','local.delta.collector.InputChecks','local.delta.collector.PreviewChecks','local.delta.collector.ServiceChecks','com.aliothmoon.maafw.root.ExitChecks','local.delta.collector.WakeChecks','local.delta.collector.UnlockChecks','local.delta.collector.PowerTransitionChecks','local.delta.collector.GestureDataChecks'){
    & "$Jdk/bin/java.exe" -ea '-Dfile.encoding=UTF-8' -classpath "$out;$lib;$android" $check
    if($LASTEXITCODE){throw "Failed: $check"}
}
