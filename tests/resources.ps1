#requires -Version 7.2
# GitHub and R2 connections terminate at loopback. Never opens a device or real distribution service.
param(
    [Parameter(Mandatory)][string]$Jdk,
    [string]$Work=(Join-Path $env:TEMP ('resource-check-'+[guid]::NewGuid())),
    [string]$Sample,
    [string]$Mirror,
    [string]$AppStage,
    [string]$MaaShared,
    [string]$MaaGraph,
    [string]$JsonJar,
    [switch]$FullBudget
)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$src=Join-Path $root 'src/local/delta/collector'
$tests=Join-Path $PSScriptRoot 'resources'
if(Test-Path -LiteralPath $Work){throw 'Use a fresh resource test directory'}
$Work=(New-Item -ItemType Directory -Path $Work).FullName
"Resource checks directory $Work"
$javac=Join-Path $Jdk 'bin/javac.exe'
$java=Join-Path $Jdk 'bin/java.exe'
$utf8=[Text.UTF8Encoding]::new($false,$true)
if(!$Sample){
    $Sample=Join-Path $Work 'game-data.json'
    [IO.File]::WriteAllText($Sample,('{"additionalTerms":["仓库已无空位"]}'+[char]10),$utf8)
}
if(!$Mirror){
    $Mirror=Join-Path $Work 'mirror'
    & "$root/tools/New-RecognitionRelease.ps1" -Jdk $Jdk -Dictionary $Sample -Version 1 -MinApkCode 25 -MaxApkCode 25 -Notes '本地词表示例' -OutputDirectory $Mirror -Work "$Work/pack"
}
if((Get-FileHash -LiteralPath "$Mirror/releases/download/resources-v1/script.zip").Hash -cne (Get-FileHash -LiteralPath "$Mirror/r2/recognition/v3/resources-v1/script.zip").Hash){throw 'Wrong mirror fixture'}
$common=@('-Dfile.encoding=UTF-8','-Dsun.stdout.encoding=UTF-8','-Dsun.stderr.encoding=UTF-8',"-Djava.io.tmpdir=$Work",'-ea')
$classes=[IO.Directory]::CreateDirectory("$Work/classes").FullName
$cp=$classes
$files=@("$root/tools/ResourcePackager.java","$tests/LocalRelease.java","$tests/GamePackChecks.java","$tests/ResourceChecks.java","$tests/MirrorChecks.java","$tests/ScriptPackChecks.java")
if($AppStage){
    $AppStage=(Resolve-Path -LiteralPath $AppStage).Path
    if(!(Test-Path "$AppStage/classes/local/delta/collector/RecognitionResources.class")){throw 'Use a build.ps1 App stage with resource updates'}
    $cp+=";$AppStage/classes"
}else{
    $files+=@('SeasonData','GameData','ResourceJson','ResourcePack','ResourceReleases','ResourceMirrors','ResourceStore','WarehouseTerms','RecognitionResources','RoundResources') |
        ForEach-Object {"$src/$_.java"}
    # The interface number comes from ScriptHost. Its Android types are not needed here.
    $api=[regex]::Match((Get-Content -LiteralPath "$root/src/local/delta/bridge/ScriptHost.java" -Raw),'int API=(\d+);').Groups[1].Value
    [void](New-Item -ItemType Directory -Path "$Work/bridge")
    [IO.File]::WriteAllText("$Work/bridge/ScriptHost.java","package local.delta.bridge;`npublic interface ScriptHost {int API=$api;}`n",$utf8)
    $files+="$Work/bridge/ScriptHost.java"
}

$main=Get-Content -LiteralPath "$src/Main.java" -Raw
function Get-RecognitionHook([string]$First,[string]$After){
    $start=$main.IndexOf($First)
    if($start -lt 0){throw "Missing Main method $First"}
    $end=$main.IndexOf($After,$start+1)
    if($end -le $start){throw "Main method boundary $After"}
    return $main.Substring($start,$end-$start)
}
$hooks=Get-Content -LiteralPath "$tests/RoundHooks.java.in" -Raw
$hooks=$hooks.Replace('/* round methods */',(Get-RecognitionHook 'private void beginRound()' 'void progress(String message)'))
$hooks=$hooks.Replace('/* finish methods */',(Get-RecognitionHook 'private void finishTask()' 'private boolean scheduleRoundRetry('))
[IO.File]::WriteAllText("$classes/RoundHooks.java",$hooks,$utf8)
$files+="$classes/RoundHooks.java"
foreach($line in 'RoundResources snapshot=roundResources;', 'RoundResources reading=snapshot.retain()', 'new CollectTask(this,reading.pack,run.trace,balance,runMode)', 'finishTask(preserve);'){
    if(!$main.Contains($line)){throw "Missing round wiring $line"}
}
$collect=Get-Content -LiteralPath "$src/CollectTask.java" -Raw
$start=$collect.IndexOf('private RoundReport play(')
$end=$collect.IndexOf('public String mode()',$start)
if($start -lt 0 -or $end -le $start){throw 'Missing script start in CollectTask'}
$switch=(Get-Content -LiteralPath "$tests/ScriptSwitch.java.in" -Raw).Replace('/* round methods */',$collect.Substring($start,$end-$start))
$switchClasses=[IO.Directory]::CreateDirectory("$Work/switch").FullName
[IO.File]::WriteAllText("$switchClasses/ScriptSwitch.java",$switch,$utf8)
[IO.File]::WriteAllText("$switchClasses/ScriptHost.java","package local.delta.bridge;`npublic interface ScriptHost {}`n",$utf8)
& $javac --release 8 -encoding UTF-8 -d $switchClasses "$switchClasses/ScriptSwitch.java" "$switchClasses/ScriptHost.java" "$root/src/local/delta/bridge/Script.java" "$root/src/local/delta/bridge/RoundReport.java"
if($LASTEXITCODE){throw 'Script switch compilation failed'}
& $java @common -cp $switchClasses local.delta.collector.ScriptSwitch
if($LASTEXITCODE){throw 'Script switch checks failed'}

if($MaaShared -or $MaaGraph){
    if(!$MaaShared -or !$MaaGraph -or !$JsonJar){throw 'Pass MaaShared, MaaGraph and JsonJar together'}
    if((Get-FileHash -LiteralPath $JsonJar).Hash -cne '3CF6CD6892E32E2B4C1C39E0F52F5248A2F5B37646FDFBB79A66B46B618414ED'){throw 'Expected org.json 20240303'}
    $cp+=";$JsonJar"
    $files+=@("$tests/MaaContractChecks.java","$MaaShared/RoundTerms.java","$MaaShared/LocateOverrides.java")
}
& $javac --release 9 -encoding UTF-8 -cp $cp -d $classes @files
if($LASTEXITCODE){throw 'Resource test compilation failed'}
& $java @common -cp $cp local.delta.collector.ResourceChecks $Sample "$Work/state" $Mirror
if($LASTEXITCODE){throw 'Resource host checks failed'}
& $java @common "-Dmirror.fullBudget=$($FullBudget.IsPresent)" -cp $cp local.delta.collector.MirrorChecks $Sample "$Work/dual" $Mirror
if($LASTEXITCODE){throw 'Dual channel checks failed'}
& $java @common -cp $cp local.delta.collector.GamePackChecks "$tests/season.json" "$Work/game"
if($LASTEXITCODE){throw 'Game overlay checks failed'}
& $java @common -cp $cp local.delta.collector.ScriptPackChecks "$Work/script"
if($LASTEXITCODE){throw 'Script pack checks failed'}
& $java @common -cp $cp local.delta.collector.RoundHooks $Mirror "$Work/hooks"
if($LASTEXITCODE){throw 'Round hook checks failed'}
$panel=[IO.Directory]::CreateDirectory("$Work/panel").FullName
$view=(Get-Content -LiteralPath "$src/ResourcePanel.java" -Raw) -replace '(?m)^import android\..*$', ''
[IO.File]::WriteAllText("$panel/ResourcePanel.java",$view,$utf8)
Copy-Item -LiteralPath "$tests/PanelChecks.java.in" -Destination "$panel/PanelChecks.java"
& $javac --release 8 -encoding UTF-8 -cp $cp -d $panel "$panel/PanelChecks.java" "$panel/ResourcePanel.java"
if($LASTEXITCODE){throw 'Settings checks compilation failed'}
& $java @common -cp "$panel;$cp" local.delta.collector.PanelChecks "$Work/panel-cache" $Sample
if($LASTEXITCODE){throw 'Settings checks failed'}
if($MaaShared){
    & $java @common -cp $cp local.delta.collector.MaaContractChecks $MaaGraph "$Work/consumer" $Mirror "$Work/轮次参数.json"
    if($LASTEXITCODE){throw 'Consumer interface checks failed'}
}
