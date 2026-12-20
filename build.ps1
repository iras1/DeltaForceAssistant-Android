#requires -Version 7.2
# 构建环境和离线依赖配置见 docs/BUILD.md。
# Produces a zipaligned, unsigned APK only. No device or keystore access.
param(
    [Parameter(Mandatory)][string]$Jdk,
    [Parameter(Mandatory)][string]$Platform,
    [Parameter(Mandatory)][string]$BuildTools,
    [Parameter(Mandatory)][string]$Cache,
    [string]$Ndk = $env:ANDROID_NDK_HOME,
    [switch]$Offline
)
$ErrorActionPreference='Stop'
$Jdk=(Resolve-Path -LiteralPath $Jdk).Path
$BuildTools=(Resolve-Path -LiteralPath $BuildTools).Path
$Platform=(Resolve-Path -LiteralPath $Platform).Path
if(!(Select-String -Path "$Jdk/release" -Pattern '^JAVA_VERSION="17(\.|")' -Quiet)){throw 'Use JDK 17'}
if(!(Select-String -Path "$Jdk/release" -Pattern '^JAVA_VERSION="17\.0\.6"' -Quiet)){Write-Warning 'Different JDK build: classes.dex can change'}
if(!(Select-String -Path "$BuildTools/source.properties" -Pattern '^Pkg.Revision\s*=\s*35\.0\.0\s*$' -Quiet)){throw 'Use Build Tools 35.0.0'}
if(!(Select-String -Path "$Platform/source.properties" -Pattern '^AndroidVersion.ApiLevel\s*=\s*35\s*$' -Quiet)){throw 'Use SDK 35'}
$assets=Get-Content "$PSScriptRoot/tools/assets.json" -Raw | ConvertFrom-Json
if(Compare-Object @($assets.name) @(Get-ChildItem "$PSScriptRoot/assets" -Force -Name)){throw 'Unexpected or missing assets'}
foreach($item in $assets){
    if($item.name -notmatch '^[A-Za-z0-9_.-]+$' -or (Get-FileHash -LiteralPath "$PSScriptRoot/assets/$($item.name)").Hash -ne $item.sha256){throw "Check asset: $($item.name)"}
}
& "$PSScriptRoot/tools/Get-Dependencies.ps1" -Cache $Cache -Offline:$Offline
$Cache=(Resolve-Path -LiteralPath $Cache).Path
function Run([string]$exe,[string[]]$arguments) {
    & $exe @arguments
    if ($LASTEXITCODE) { throw "$exe returned $LASTEXITCODE" }
}
$out = Join-Path $env:TEMP ('delta-apk-' + [guid]::NewGuid())
$classes = Join-Path $out 'classes'
$gen = Join-Path $out 'generated'
New-Item -Type Directory $classes,$gen | Out-Null
$platformJar = Join-Path $Platform 'android.jar'

Add-Type -AssemblyName System.IO.Compression.FileSystem
function Expand-Component([string]$archive,[string]$part,[string]$dest){
    $zip=[IO.Compression.ZipFile]::OpenRead($archive)
    try { [IO.Compression.ZipFileExtensions]::ExtractToFile($zip.GetEntry($part),$dest) }
    finally { $zip.Dispose() }
}
$libs=@()
foreach($part in 'api','provider','shared','aidl','libsu-core','libsu-service'){
    $ext=if($part.StartsWith('libsu-')){'aar'}else{'zip'}
    Expand-Component "$Cache/$part.$ext" 'classes.jar' "$out/$part.jar"
    $libs+="$out/$part.jar"
}
Expand-Component "$Cache/libsu-service.aar" 'assets/main.jar' "$out/main.jar"
$abi='arm64-v8a'
$native=@('libonnxruntime.so','libonnxruntime4j_jni.so')
New-Item -Type Directory "$out/lib/$abi" -Force | Out-Null
Expand-Component "$Cache/ort.aar" 'classes.jar' "$out/ort.jar"
$libs+="$out/ort.jar"
foreach($so in $native){Expand-Component "$Cache/ort.aar" "jni/$abi/$so" "$out/lib/$abi/$so"}
if (!$Ndk) { throw 'Set ANDROID_NDK_HOME to the Android NDK r27d directory' }
$clang = Join-Path $Ndk 'toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe'
Run $clang @('--target=aarch64-linux-android30','-std=c11','-Oz','-fPIE','-pie','-Wall','-Wextra','-Werror',
    '-fstack-protector-strong','-D_FORTIFY_SOURCE=2','-Wl,-z,relro,-z,now,-z,max-page-size=16384',
    '-Wl,--build-id=sha1','-s',"$PSScriptRoot/native/shell_worker.c",'-o',"$out/lib/$abi/libdelta_worker.so")
$native += 'libdelta_worker.so'
$src = Join-Path $out 'src'
Copy-Item (Join-Path $PSScriptRoot 'src') $src -Recurse
$interface = Join-Path $src 'local\delta\collector\IScreen.aidl'
Run "$BuildTools/aidl.exe" @("-p$Platform/framework.aidl","-I$src","-o$gen",$interface)
$picker = Join-Path $src 'local\delta\collector\IPicker.aidl'
Run "$BuildTools/aidl.exe" @("-p$Platform/framework.aidl","-I$src","-o$gen",$picker)
$sources = @(Get-ChildItem $src,$gen -Recurse -Filter '*.java' | ForEach-Object FullName)
Run "$Jdk/bin/javac.exe" (@('-encoding','UTF-8','-source','8','-target','8','-bootclasspath',"$platformJar;$BuildTools/core-lambda-stubs.jar",'-classpath',($libs -join ';'),'-d',$classes) + $sources)
Run "$Jdk/bin/jar.exe" @('cf',"$out/app.jar",'-C',$classes,'.')
Run "$Jdk/bin/java.exe" (@('-cp',"$BuildTools/lib/d8.jar",'com.android.tools.r8.D8','--min-api','30','--lib',$platformJar,'--output',$out,"$out/app.jar") + $libs)
Copy-Item (Join-Path $PSScriptRoot 'AndroidManifest.xml') $out
New-Item -ItemType Directory "$out/assets" | Out-Null
foreach($item in $assets){Copy-Item -LiteralPath "$PSScriptRoot/assets/$($item.name)" -Destination "$out/assets"}
Copy-Item (Join-Path $PSScriptRoot 'Shizuku-LICENSE.txt') "$out/assets"
Copy-Item (Join-Path $PSScriptRoot 'libsu-LICENSE.txt') "$out/assets"
Copy-Item (Join-Path $PSScriptRoot 'LICENSE') "$out/assets/AGPL-3.0.txt"
Copy-Item "$out/main.jar" "$out/assets"
Run "$BuildTools/aapt.exe" @('package','-f','-M',"$out/AndroidManifest.xml",'-S',"$PSScriptRoot/res",'-A',"$out/assets",'-I',$platformJar,'-F',"$out/base.apk")
Push-Location $out
try { Run "$BuildTools/aapt.exe" (@('add','base.apk','classes.dex') + @($native | ForEach-Object { "lib/$abi/$_" })) } finally { Pop-Location }
Run "$BuildTools/zipalign.exe" @('-f','-P','16','4',"$out/base.apk","$out/aligned.apk")

Run "$BuildTools/zipalign.exe" @('-c','4',"$out/aligned.apk")
$bundle=[IO.Compression.ZipFile]::OpenRead("$out/aligned.apk")
try {
    foreach($f in (Get-ChildItem "$out/assets","$out/lib/$abi" -File)){
        $name=[IO.Path]::GetRelativePath($out,$f.FullName).Replace('\','/')
        $s=$bundle.GetEntry($name).Open()
        try{if((Get-FileHash -InputStream $s).Hash -ne (Get-FileHash -LiteralPath $f).Hash){throw "APK mismatch: $name"}}
        finally{$s.Dispose()}
    }
    foreach($name in 'classes.dex','resources.arsc','AndroidManifest.xml'){
        if(!$bundle.GetEntry($name).Length){throw "Missing: $name"}
    }
} finally { $bundle.Dispose() }
Run "$BuildTools/aapt.exe" @('dump','badging',"$out/aligned.apk")
$dir=New-Item -ItemType Directory -Path (Join-Path "$PSScriptRoot/build" ([guid]::NewGuid().ToString()))
$result=Join-Path $dir.FullName 'collector-arm64-v8a-unsigned.apk'
[IO.File]::Copy("$out/aligned.apk",$result)
Write-Output "UNSIGNED: $result"

