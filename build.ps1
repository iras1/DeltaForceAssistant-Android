#requires -Version 7.2
# 构建环境和离线依赖配置见 docs/BUILD.md。
# Produces a zipaligned, unsigned APK only. No device or keystore access.
param(
    [Parameter(Mandatory)][string]$Jdk,
    [Parameter(Mandatory)][string]$Platform,
    [Parameter(Mandatory)][string]$BuildTools,
    [Parameter(Mandatory)][string]$Cache,
    [string]$Ndk = $env:ANDROID_NDK_HOME,
    [string]$KotlinCache,
    [ValidateSet('Local','Beta','App')][string]$Variant='Local',
    [string]$OutputDirectory,
    [switch]$Offline,
    [string]$ResourceRepository="",
    [string]$ResourceDomain="",
    [string]$ResourcePublicKey=""
)
$ErrorActionPreference='Stop'
$Jdk=(Resolve-Path -LiteralPath $Jdk).Path
$BuildTools=(Resolve-Path -LiteralPath $BuildTools).Path
$Platform=(Resolve-Path -LiteralPath $Platform).Path
if(!(Select-String -Path "$Jdk/release" -Pattern '^JAVA_VERSION="17(\.|")' -Quiet)){throw 'Use JDK 17'}
if(!(Select-String -Path "$Jdk/release" -Pattern '^JAVA_VERSION="17\.0\.6"' -Quiet)){Write-Warning 'Different JDK build: classes.dex can change'}
if(!(Select-String -Path "$BuildTools/source.properties" -Pattern '^Pkg.Revision\s*=\s*35\.0\.0\s*$' -Quiet)){throw 'Use Build Tools 35.0.0'}
if(!(Select-String -Path "$Platform/source.properties" -Pattern '^AndroidVersion.ApiLevel\s*=\s*35\s*$' -Quiet)){throw 'Use SDK 35'}
$trust=""
if($ResourceRepository -or $ResourceDomain -or $ResourcePublicKey){
    if(!$ResourcePublicKey -or (!$ResourceRepository -and !$ResourceDomain)){throw 'Supply public SPKI plus at least one source'}
    if($ResourceRepository -and ($ResourceRepository -cnotmatch '\A[A-Za-z0-9][A-Za-z0-9-]{0,38}/(?!\.{1,2}\z)[A-Za-z0-9_.-]{1,100}\z')){throw 'Invalid resource repository'}
    if($ResourceDomain -and ($ResourceDomain.Length -gt 253 -or $ResourceDomain -cnotmatch '\A(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}\z')){throw 'Use a dedicated custom hostname'}
    $spki=[IO.File]::ReadAllBytes((Resolve-Path -LiteralPath $ResourcePublicKey).Path)
    $ec=[Security.Cryptography.ECDsa]::Create()
    try{
        $used=0
        $ec.ImportSubjectPublicKeyInfo($spki,[ref]$used)
        if($used -ne $spki.Length -or $ec.ExportParameters($false).Curve.Oid.Value -ne '1.2.840.10045.3.1.7'){throw 'Expected a P-256 SPKI'}
        $trust=[Convert]::ToBase64String($spki)
    }finally{$ec.Dispose()}
}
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
if(!$KotlinCache){ $KotlinCache=Join-Path $Cache 'kotlin-2.3.21' }
$compiler=& "$PSScriptRoot/tools/Get-Kotlin.ps1" -Cache $KotlinCache -Offline:$Offline
$stdlib=$compiler.Stdlib
$out = Join-Path $env:TEMP ('delta-apk-' + [guid]::NewGuid())
Write-Host "Android runtime ($Variant): $out"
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

New-Item -Type Directory "$out/lib/$abi","$out/include" -Force | Out-Null
$native=@("libonnxruntime.so")
Expand-Component "$Cache/ort.aar" "jni/$abi/libonnxruntime.so" "$out/lib/$abi/libonnxruntime.so"
# Compile with the versioned C API.
Expand-Component "$Cache/ort.aar" 'headers/onnxruntime_c_api.h' "$out/include/onnxruntime_c_api.h"
if (!$Ndk) { throw 'Set ANDROID_NDK_HOME to the Android NDK r27d directory' }
$clang = Join-Path $Ndk 'toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe'
Run $clang @('--target=aarch64-linux-android30','-std=c11','-Oz','-fPIE','-pie','-Wall','-Wextra','-Werror',
    '-fstack-protector-strong','-D_FORTIFY_SOURCE=2','-Wl,-z,relro,-z,now,-z,max-page-size=16384',
    '-Wl,--build-id=sha1','-s',"$PSScriptRoot/native/shell_worker.c",'-o',"$out/lib/$abi/libdelta_worker.so")
$native += 'libdelta_worker.so'
$src = Join-Path $out 'src'
# App preserves the existing namespace and updater. Local and Beta each have their own identity.
# Generate all three from the same manifest, Java code and AIDL to keep all runtime fixes shared.
$manifest=[IO.File]::ReadAllText("$PSScriptRoot/AndroidManifest.xml")
if(([xml]$manifest).manifest.package -cne 'local.delta.collector'){throw 'Unexpected source package'}
$application='local.delta.collector'
if($Variant -eq 'Local'){
    $application='local.delta.maatest'
    $manifest=$manifest.Replace('local.delta.collector',$application).Replace('android:versionCode="30"','android:versionCode="32"')
}elseif($Variant -eq 'Beta'){
    $application='local.delta.integrationtest021'
    $manifest=$manifest.Replace('local.delta.collector',$application).Replace('android:label="特勤处助手','android:label="特勤处助手Beta')
}

Run $clang @('--target=aarch64-linux-android30','-std=c11','-O2','-Wall','-Wextra','-Werror','-fPIC','-shared',
    '-fstack-protector-strong','-D_FORTIFY_SOURCE=2','-Wl,-z,relro,-z,now,-z,max-page-size=16384',
    '-Wl,--no-undefined','-Wl,--build-id=sha1','-s',"-I$out/include","$PSScriptRoot/native/legacy_ocr.c",'-ldl','-o',"$out/lib/$abi/libdelta_ocr.so")
$native += "libdelta_ocr.so"
$client=Join-Path $src $application.Replace('.','/')
[void][IO.Directory]::CreateDirectory($client)
$utf8=[Text.UTF8Encoding]::new($false,$true)
foreach($file in Get-ChildItem -File -Recurse -LiteralPath "$PSScriptRoot/src/local/delta/collector"){
    if($file.Extension -notin @('.java','.aidl')){throw "Unexpected entry: $($file.Name)"}
    $target=Join-Path $client ([IO.Path]::GetRelativePath("$PSScriptRoot/src/local/delta/collector",$file.FullName))
    [void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($target))
    $sourceFile=$file.FullName
    if($Variant -ne 'App' -and $file.Name -ceq 'AppUpdates.java'){
        $sourceFile=Join-Path $PSScriptRoot ("variants/"+$Variant.ToLowerInvariant()+"/AppUpdates.java")
    }
    $content=[IO.File]::ReadAllText($sourceFile,$utf8).Replace('local.delta.collector',$application)
    if($trust -and $file.Name -ceq 'ResourceUpdates.java'){
        $content=$content.Replace('REPOSITORY=""','REPOSITORY="'+$ResourceRepository+'"').Replace('R2_DOMAIN=""','R2_DOMAIN="'+$ResourceDomain+'"').Replace('PUBLIC_KEY_SPKI=""','PUBLIC_KEY_SPKI="'+$trust+'"')
    }
    [IO.File]::WriteAllText($target,$content,$utf8)
}
# An updated script is compiled against these names, so they are the same in every variant.
Copy-Item -Recurse -LiteralPath "$PSScriptRoot/src/local/delta/bridge" -Destination "$src/local/delta/bridge"
$maaSources=Join-Path $PSScriptRoot 'maa'
$kotlinSources=@(Get-ChildItem -LiteralPath $maaSources -Recurse -File -Filter '*.kt' | Sort-Object FullName | ForEach-Object FullName)
$kotlinClasses=Join-Path $out 'maa'
[void][IO.Directory]::CreateDirectory($kotlinClasses)
# Only the locked compiler paths are allowed. Only stdlib and coroutines go to D8.
Run "$Jdk/bin/java.exe" (@('-cp',$compiler.Classpath,'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
    '-no-reflect','-no-stdlib','-jvm-target','1.8','-module-name','maa_delta',
    '-classpath',((@($platformJar,$stdlib,$compiler.Coroutines)+$libs) -join ';'),'-d',$kotlinClasses)+$kotlinSources)
Run "$Jdk/bin/jar.exe" @('cf',"$out/maa.jar",'-C',$kotlinClasses,'.')
$libs+=@("$out/maa.jar",$stdlib,$compiler.Coroutines)
$interface = Join-Path $client 'IScreen.aidl'
Run "$BuildTools/aidl.exe" @("-p$Platform/framework.aidl","-I$src","-o$gen",$interface)
$picker = Join-Path $client 'IPicker.aidl'
Run "$BuildTools/aidl.exe" @("-p$Platform/framework.aidl","-I$src","-o$gen",$picker)
$sources = @(Get-ChildItem $src,$gen,$maaSources -Recurse -Filter '*.java' | Sort-Object FullName | ForEach-Object FullName)
# Keep the complete source list outside the Windows command-line length limit.
$sourceList="$out/java-sources.txt"
[IO.File]::WriteAllLines($sourceList,[string[]]($sources|ForEach-Object {'"'+$_.Replace('\','/')+'"'}),[Text.UTF8Encoding]::new($false))
Run "$Jdk/bin/javac.exe" (@('-J-Dfile.encoding=UTF-8','-J-Duser.language=en','-encoding','UTF-8','-source','8','-target','8','-bootclasspath',"$platformJar;$BuildTools/core-lambda-stubs.jar",'-classpath',(($libs+@($compiler.Annotations)) -join ';'),'-d',$classes) + @("@$sourceList"))
Run "$Jdk/bin/jar.exe" @('cf',"$out/app.jar",'-C',$classes,'.')
Run "$Jdk/bin/java.exe" (@('-cp',$compiler.D8,'com.android.tools.r8.D8','--min-api','30','--lib',$platformJar,'--output',$out,"$out/app.jar") + $libs)
[IO.File]::WriteAllText("$out/AndroidManifest.xml",$manifest,$utf8)
New-Item -ItemType Directory "$out/assets" | Out-Null
foreach($item in $assets){Copy-Item -LiteralPath "$PSScriptRoot/assets/$($item.name)" -Destination "$out/assets"}
Copy-Item (Join-Path $PSScriptRoot 'Shizuku-LICENSE.txt') "$out/assets"
Copy-Item (Join-Path $PSScriptRoot 'libsu-LICENSE.txt') "$out/assets"
Copy-Item (Join-Path $PSScriptRoot 'LICENSE') "$out/assets/AGPL-3.0.txt"
foreach($notice in Get-ChildItem -LiteralPath "$PSScriptRoot/licenses" -File){
    Copy-Item -LiteralPath $notice.FullName -Destination "$out/assets/$($notice.Name)"
}
Copy-Item "$out/main.jar" "$out/assets"
Run "$BuildTools/aapt.exe" @('package','-f','-M',"$out/AndroidManifest.xml",'-S',"$PSScriptRoot/res",'-A',"$out/assets",'-I',$platformJar,'-F',"$out/base.apk")
Push-Location $out
try { Run "$BuildTools/aapt.exe" (@('add','base.apk','classes.dex') + @($native | ForEach-Object { "lib/$abi/$_" })) } finally { Pop-Location }
Run "$BuildTools/zipalign.exe" @('-f','-P','16','4',"$out/base.apk","$out/aligned.apk")

Run "$BuildTools/zipalign.exe" @('-c','-P','16','4',"$out/aligned.apk")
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
$dexNames=@(Get-ChildItem -LiteralPath $out -Filter 'classes*.dex' -File)
if($dexNames.Count -ne 1){throw "Unexpected multidex or missing dex"}
Run "$BuildTools/aapt.exe" @('dump','badging',"$out/aligned.apk")
if(!$OutputDirectory){$OutputDirectory=Join-Path "$PSScriptRoot/build/$Variant" ([guid]::NewGuid().ToString())}
if(Test-Path -LiteralPath $OutputDirectory){throw 'Use a fresh output directory'}
$dir=New-Item -ItemType Directory -Path $OutputDirectory
$result=Join-Path $dir.FullName 'collector-arm64-v8a-unsigned.apk'
[IO.File]::Copy("$out/aligned.apk",$result)
Write-Output "UNSIGNED: $result"
