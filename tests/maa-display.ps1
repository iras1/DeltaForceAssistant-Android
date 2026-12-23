#requires -Version 7.2
# Host tests only. Compile production Kotlin against the SDK first, then load
# these isolated fake Android services on the JVM. No device, live capture, game or input.
param(
    [Parameter(Mandatory)][string]$Jdk,
    [Parameter(Mandatory)][string]$Platform,
    [Parameter(Mandatory)][string]$KotlinCache,
    [Parameter(Mandatory)][string]$Work
)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$compiler=& "$root/tools/Get-Kotlin.ps1" -Cache $KotlinCache -Offline
$android=Join-Path $Platform 'android.jar'
$lib=$compiler.Stdlib
$source="$root/maa/com/aliothmoon/maafw"
$java="$root/src/local/delta/collector"
if(Test-Path -LiteralPath $Work){throw "Expected a fresh directory: $Work"}
$out=[IO.Directory]::CreateDirectory($Work).FullName
$classes=[IO.Directory]::CreateDirectory("$out/classes").FullName
$runtime=@("$source/constant/DefaultDisplayConfig.kt")
foreach($name in 'DisplayLifecycle','DisplayHelper','DisplayWindows','FrameCaptureHelper','PowerController',
        'PrimaryDisplayManager','VirtualDisplayManager','VirtualFrameCapture','ScreenManager'){
    $runtime+="$source/remote/internal/$name.kt"
}
$compilerArgs=@('-Dfile.encoding=UTF-8','-cp',$compiler.Classpath,'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
    '-no-stdlib','-no-reflect','-jvm-target','1.8')
& "$Jdk/bin/java.exe" @compilerArgs -classpath "$lib;$android" -d "$out/runtime.jar" @runtime
if($LASTEXITCODE){throw 'Display production compile failed'}
$fixtures=@(Get-ChildItem -LiteralPath "$PSScriptRoot/maa-display" -Filter '*.kt' -File |
    Sort-Object FullName | ForEach-Object FullName)
& "$Jdk/bin/java.exe" @compilerArgs -classpath "$out/runtime.jar;$lib;$android" -d "$out/fixtures.jar" @fixtures
if($LASTEXITCODE){throw 'Display fixture compile failed'}
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -classpath "$android" -d $classes `
    "$PSScriptRoot/maa/android/util/Log.java" "$java/NativeCapture.java" "$java/NativeLayers.java" `
    "$PSScriptRoot/NativeScreenChecks.java" "$PSScriptRoot/maa-display/CaptureChecks.java"
if($LASTEXITCODE){throw 'Native capture compile failed'}
foreach($check in 'displaychecks.DisplayChecksKt','local.delta.collector.NativeScreenChecks','local.delta.collector.CaptureChecks'){
    & "$Jdk/bin/java.exe" -ea '-Dfile.encoding=UTF-8' -classpath "$classes;$out/fixtures.jar;$out/runtime.jar;$lib;$android" $check
    if($LASTEXITCODE){throw "Failed: $check"}
}
