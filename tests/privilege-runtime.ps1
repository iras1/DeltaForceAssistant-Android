#requires -Version 7.2
# JVM-only. No device, worker launch, shell command or request for a real permission.
param(
    [Parameter(Mandatory)][string]$Jdk,
    [Parameter(Mandatory)][string]$Platform,
    [Parameter(Mandatory)][string]$KotlinCache,
    [string]$Work=(Join-Path ([IO.Path]::GetTempPath()) ('maa-privilege-'+[guid]::NewGuid()))
)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$maa="$root/maa/com/aliothmoon/maafw"
$compiler=& "$root/tools/Get-Kotlin.ps1" -Cache $KotlinCache -Offline
$out=[IO.Directory]::CreateDirectory($Work).FullName
$lib="$($compiler.Stdlib);$($compiler.Coroutines);$Platform/android.jar"
$sources=@(
    "$maa/domain/RemoteBackend.kt","$maa/root/RootServiceBootstrapRegistry.kt","$maa/remote/OwnerHeartbeat.kt",
    "$maa/privileged/ProcessServiceConnectorBackend.kt","$maa/privileged/RemoteServiceConnectorBackend.kt",
    "$maa/privileged/ProcessSpawner.kt","$PSScriptRoot/privilege/RegistryChecks.kt"
)
& "$Jdk/bin/java.exe" '-Dfile.encoding=UTF-8' -cp $compiler.Classpath org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 1.8 -classpath $lib -d $out @sources
if($LASTEXITCODE){throw 'Registry checks compilation failed'}
$fixture=Get-Content -LiteralPath "$PSScriptRoot/privilege/AccessReplay.java.in" -Raw
foreach($name in 'ShizukuManager','RemoteAccessCoordinator'){
    $body=Get-Content -LiteralPath "$maa/privileged/$name.java" -Raw
    $class=$body.Substring($body.IndexOf('final class '+$name))
    $fixture=$fixture.Replace("// INSERT_$name","static $class")
}
[IO.File]::WriteAllText("$out/AccessReplay.java",$fixture)
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -classpath "$out;$lib" -d $out "$out/AccessReplay.java" "$maa/privileged/RootBootstrap.java" "$maa/privileged/ServerLease.java" "$maa/privileged/ShizukuReadiness.java" "$maa/root/ProcessExit.java" "$PSScriptRoot/maa/android/util/Log.java" "$PSScriptRoot/privilege/WorkerExitChecks.java"
if($LASTEXITCODE){throw 'Access checks compilation failed'}
foreach($check in 'checks.RegistryChecksKt','com.aliothmoon.maafw.privileged.AccessReplay','com.aliothmoon.maafw.root.WorkerExitChecks'){
    & "$Jdk/bin/java.exe" -ea '-Dfile.encoding=UTF-8' -classpath "$out;$lib" $check
    if($LASTEXITCODE){throw "Failed: $check"}
}
