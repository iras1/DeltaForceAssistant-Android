#requires -Version 7.2
# Compiles the game script as a separate module for a signed update: the same sources as in the APK, in
# their own package. Only GameScript and the classes it uses are included. No device, key or network access.
param(
    [Parameter(Mandatory)][string]$Jdk,
    [Parameter(Mandatory)][string]$Platform,
    [Parameter(Mandatory)][string]$BuildTools,
    [Parameter(Mandatory)][string]$KotlinCache,
    [Parameter(Mandatory)][string]$Output,
    [string]$Source=(Split-Path $PSScriptRoot),
    [string]$Work=(Join-Path $env:TEMP ('script-module-'+[guid]::NewGuid()))
)
$ErrorActionPreference='Stop'
if((Test-Path -LiteralPath $Output) -or (Test-Path -LiteralPath $Work)){throw 'Use a fresh output file and work directory'}
$Work=(New-Item -ItemType Directory -Path $Work).FullName
$utf8=[Text.UTF8Encoding]::new($false,$true)
function Run([string]$exe,[string[]]$arguments){
    & $exe @arguments
    if($LASTEXITCODE){throw "$exe returned $LASTEXITCODE"}
}
$module=(New-Item -ItemType Directory "$Work/src/local/delta/script").FullName
foreach($file in Get-ChildItem -LiteralPath "$Source/src/local/delta/collector" -Filter '*.java' -File){
    [IO.File]::WriteAllText("$module/$($file.Name)",[IO.File]::ReadAllText($file.FullName,$utf8).Replace('local.delta.collector','local.delta.script'),$utf8)
}
$bridge=(New-Item -ItemType Directory "$Work/bridge").FullName
$classes=(New-Item -ItemType Directory "$Work/classes").FullName
$common=@('-J-Duser.language=en','-nowarn','-encoding','UTF-8','-source','8','-target','8','-bootclasspath',"$Platform/android.jar;$BuildTools/core-lambda-stubs.jar")
Run "$Jdk/bin/javac.exe" ($common+@('-d',$bridge)+@((Get-ChildItem "$Source/src/local/delta/bridge/*.java").FullName))
Run "$Jdk/bin/javac.exe" ($common+@('-cp',$bridge,'-sourcepath',"$Work/src",'-d',$classes,"$module/GameScript.java"))
$names=@(Get-ChildItem $classes -Recurse -Filter '*.class' | ForEach-Object BaseName)
foreach($app in 'Main','CollectTask','GameSecret','NativeScreen','ResourcePack'){
    if($app -in $names){throw "The script must not use $app"}
}
$compiler=& "$PSScriptRoot/Get-Kotlin.ps1" -Cache $KotlinCache -Offline
Run "$Jdk/bin/jar.exe" @('cf',"$Work/bridge.jar",'-C',$bridge,'.')
Run "$Jdk/bin/jar.exe" @('cf',"$Work/script.jar",'-C',$classes,'.')
Run "$Jdk/bin/java.exe" @('-cp',$compiler.D8,'com.android.tools.r8.D8','--release','--min-api','30','--lib',"$Platform/android.jar",'--classpath',"$Work/bridge.jar",'--output',$Work,"$Work/script.jar")
Copy-Item -LiteralPath "$Work/classes.dex" -Destination $Output
"SCRIPT $((Get-Item -LiteralPath $Output).Length) bytes, classes=$($names.Count), SHA256 $((Get-FileHash -LiteralPath $Output).Hash)"
