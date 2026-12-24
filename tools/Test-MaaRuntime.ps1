#requires -Version 7.2
# Offline only. Do not connect to a device, fetch dependencies, use credentials or send notifications.
param(
    [Parameter(Mandatory)][string]$Jdk,
    [Parameter(Mandatory)][string]$Platform,
    [Parameter(Mandatory)][string]$KotlinCache,
    [Parameter(Mandatory)][string]$JsonJar,
    [string]$AppStage,
    [string]$UpstreamGit,
    [string]$Work=(Join-Path $env:TEMP ('maa-verify-'+[guid]::NewGuid()))
)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$tests=Join-Path $root 'tests'
$Jdk=(Resolve-Path -LiteralPath $Jdk).Path
$Platform=(Resolve-Path -LiteralPath $Platform).Path
$KotlinCache=(Resolve-Path -LiteralPath $KotlinCache).Path
$JsonJar=(Resolve-Path -LiteralPath $JsonJar).Path
if((Get-FileHash -LiteralPath $JsonJar).Hash -cne '3CF6CD6892E32E2B4C1C39E0F52F5248A2F5B37646FDFBB79A66B46B618414ED'){
    throw 'Expected org.json:json:20240303 for the host-only tests'
}
if($AppStage){
    $AppStage=(Resolve-Path -LiteralPath $AppStage).Path
    foreach($entry in 'classes/local/delta/collector/Main.class','maa.jar','aligned.apk'){
        if(!(Test-Path -LiteralPath "$AppStage/$entry" -PathType Leaf)){throw 'Pass the staging directory from build.ps1 -Variant App'}
    }
}
if(Test-Path -LiteralPath $Work){throw 'Use a fresh test directory'}
$Work=[IO.Directory]::CreateDirectory($Work).FullName
$before=@($env:TEMP,$env:TMP,$env:DF_JSON_JAR)
try{
    $env:TEMP=$Work
    $env:TMP=$Work
    $env:DF_JSON_JAR=$JsonJar
    & "$PSScriptRoot/Test-MaaSources.ps1" -UpstreamGit $UpstreamGit
    $kotlinTests=@('maa-runtime','maa-display','privilege-runtime')
    $suites=$kotlinTests+@('runtime-command','connection','root-control','permissions','integration',
        'GameAudioReplay','RoundAudioReplay','diagnostics','market','collector','resources')
    foreach($name in $suites){
        $options=@{Jdk=$Jdk}
        if($name -in $kotlinTests){
            $options.Platform=$Platform
            $options.KotlinCache=$KotlinCache
            $options.Work=Join-Path $Work $name
        }elseif($name -eq 'resources'){
            $options.Work=Join-Path $Work $name
            if($AppStage){$options.AppStage=$AppStage}
            $options.MaaShared="$root/src/local/delta/collector"
            $options.MaaGraph="$root/assets/maa_claims.json"
            $options.JsonJar=$JsonJar
        }elseif($name -in 'connection','runtime-command','GameAudioReplay','RoundAudioReplay'){
            $options.Work=Join-Path $Work $name
        }elseif($name -eq 'root-control'){
            $options.Output=Join-Path $Work $name
        }elseif($name -in 'collector','permissions'){
            $options.Platform=$Platform
        }
        Write-Host "Running $name"
        & "$tests/$name.ps1" @options
        if($LASTEXITCODE){throw "Failed $name"}
    }
    "PASS offline suites=$($suites.Count)"
    if($AppStage){
        $dest=[IO.Directory]::CreateDirectory("$Work/app-checks").FullName
        $names=@('GameProbe','ShizukuSetup','RunLog','SecretEncoding','Startup','PatrolState','Guide','Update')
        $files=@("$tests/reference/DisplayOccupancy.java")+@($names|ForEach-Object{"$tests/${_}Checks.java"})
        $cp="$AppStage/classes;$AppStage/maa.jar;$AppStage/*;$Platform/android.jar;$KotlinCache/kotlin-stdlib-2.3.21.jar;$KotlinCache/kotlinx-coroutines-core-jvm-1.8.0.jar"
        & "$Jdk/bin/javac.exe" --release 17 -encoding UTF-8 -cp $cp -d $dest @files
        if($LASTEXITCODE){throw 'App class test compilation failed'}
        foreach($name in $names){
            & "$Jdk/bin/java.exe" "-Djava.io.tmpdir=$dest" -ea -cp "$dest;$cp" "local.delta.collector.${name}Checks" "$AppStage/aligned.apk"
            if($LASTEXITCODE){throw "Failed ${name}Checks"}
        }
        "PASS App class suites=$($names.Count)"
    }else{
        Write-Host 'Additional App class checks need -AppStage'
    }
}finally{
    $env:TEMP,$env:TMP,$env:DF_JSON_JAR=$before
}
