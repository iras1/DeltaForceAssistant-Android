#requires -Version 7.2
# Verify either the unsigned App namespace or a signed, isolated local installation.
# Never accept an App APK in the test signing path. No keystore, installation or network operations.
[CmdletBinding(DefaultParameterSetName='Local')]
param(
    [Parameter(Mandatory)][string]$Jdk,
    [Parameter(Mandatory)][string]$BuildTools,
    [Parameter(Mandatory)][string]$Unsigned,
    [Parameter(Mandatory,ParameterSetName='App')][switch]$App,
    [Parameter(ParameterSetName='Local')][switch]$Beta,
    [Parameter(Mandatory,ParameterSetName='Local')][string]$Signed,
    [Parameter(Mandatory,ParameterSetName='Local')][ValidatePattern('^[a-fA-F0-9]{64}$')][string]$ExpectedCertSha256
)
$ErrorActionPreference='Stop'
$Unsigned=(Resolve-Path -LiteralPath $Unsigned).Path
$local=$PSCmdlet.ParameterSetName -eq 'Local'
$label=if($Beta){'特勤处助手Beta'}else{'特勤处助手'}
$package=if($Beta){'local.delta.integrationtest021'}elseif($local){'local.delta.maatest'}else{'local.delta.collector'}
$other=if($local){'local.delta.collector'}else{'local.delta.maatest'}
$code=if($local -and !$Beta){32}else{30}
$version='1.4.1'
$apkPath=if($local){(Resolve-Path -LiteralPath $Signed).Path}else{$Unsigned}
$root=Split-Path $PSScriptRoot
$certs=@(& "$Jdk/bin/java.exe" -jar "$BuildTools/lib/apksigner.jar" verify --verbose --print-certs $apkPath 2>&1)
$certStatus=$LASTEXITCODE
if($local){
    $digests=@($certs | Where-Object {$_ -match '^Signer #\d+ certificate SHA-256 digest: '})
    if($certStatus -or $digests.Count -ne 1 -or ($digests[0] -split ': ')[-1] -ne $ExpectedCertSha256 -or !($certs -match 'Verified using v3 scheme.*true')){throw 'Unexpected certificate or APK signature'}
}else{
    if(!$certStatus -or !(($certs | Out-String) -match 'Missing META-INF/MANIFEST.MF|No JAR signatures|No META-INF|No signatures')){throw 'Expected unsigned application build'}
}
& "$BuildTools/zipalign.exe" -c -P 16 4 $apkPath
if($LASTEXITCODE){throw 'Invalid alignment'}
# On Windows aapt cannot reliably parse a non-ASCII absolute path. Use the
# APK directory as its working directory, without making a copy of the APK.
$aapt=(Resolve-Path -LiteralPath "$BuildTools/aapt.exe").Path
$leaf=Split-Path $apkPath -Leaf
if($leaf -match '[^\x20-\x7e]' -or $leaf.StartsWith('-')){throw 'Use the supplied ASCII APK filename'}
Push-Location -LiteralPath (Split-Path $apkPath -Parent)
try{
    $badging=@(& $aapt dump badging $leaf)
    $expected="package: name='$package' versionCode='$code' versionName='$version'"
    if($LASTEXITCODE -or !($badging -match ('^'+[regex]::Escape($expected))) -or !($badging -match "^native-code: 'arm64-v8a'$") -or !($badging -match "^application-label:'$label'$")){throw 'Unexpected app name, version, identity or ABI'}
    $xml=(& $aapt dump xmltree $leaf AndroidManifest.xml) -join " "
    if($LASTEXITCODE -or $xml.Contains($other) -or ($Beta -and $xml.Contains('local.delta.maatest'))){throw 'Provider isolation failed'}
    foreach($suffix in '.control.compat','.shizuku','.update','.primer'){
        if(!$xml.Contains($package+$suffix)){throw "Missing isolated identity $suffix"}
    }
}finally{Pop-Location}

function Get-Payload([string]$File,[bool]$AllowSignature){
    $archive=[IO.Compression.ZipFile]::OpenRead($File)
    try{
        $seen=[Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
        foreach($entry in $archive.Entries){
            $name=$entry.FullName
            if(!$seen.Add($name)){throw "Duplicate entry: $name"}
            if($AllowSignature -and $name -match '^META-INF/(MANIFEST\.MF|[^/]+\.(SF|RSA|DSA|EC))$'){continue}
            $stream=$entry.Open()
            try{"$name $((Get-FileHash -InputStream $stream).Hash)"}finally{$stream.Dispose()}
        }
    }finally{$archive.Dispose()}
}
$before=@(Get-Payload $Unsigned $false)
$after=if($local){@(Get-Payload $apkPath $true)}else{$before}
if(Compare-Object $before $after -CaseSensitive){throw 'Signed payload differs from build'}
foreach($doc in Get-ChildItem -LiteralPath "$root/licenses" -File){
    if("assets/$($doc.Name) $((Get-FileHash -LiteralPath $doc.FullName).Hash)" -cnotin $after){throw 'License mismatch'}
}
if("assets/THIRD-PARTY.md $((Get-FileHash -LiteralPath "$root/assets/THIRD-PARTY.md").Hash)" -cnotin $after){throw 'Third-party notice mismatch'}

# Read class definitions, not string literals that merely mention a class.
$apk=[IO.Compression.ZipFile]::OpenRead($apkPath)
try{
    if(@($apk.Entries|Where-Object {$_.FullName -match '^classes[0-9]*\.dex$'}).Count -ne 1){throw 'Unexpected multidex'}
    $in=$apk.GetEntry('classes.dex').Open()
    $data=[IO.MemoryStream]::new()
    try{$in.CopyTo($data);$dex=$data.ToArray()}finally{$in.Dispose();$data.Dispose()}
}finally{$apk.Dispose()}
if([Text.Encoding]::ASCII.GetString($dex,0,3) -cne 'dex'){throw 'Wrong DEX magic'}
$strings=[BitConverter]::ToInt32($dex,60)
$types=[BitConverter]::ToInt32($dex,68)
$count=[BitConverter]::ToInt32($dex,96)
$definitions=[BitConverter]::ToInt32($dex,100)
$classes=[Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
for($n=0;$n -lt $count;$n++){
    $type=[BitConverter]::ToInt32($dex,($definitions+32*$n))
    $name=[BitConverter]::ToInt32($dex,($types+4*$type))
    $start=[BitConverter]::ToInt32($dex,($strings+4*$name))
    do{$more=$dex[$start] -band 128;$start++}while($more)
    $end=[Array]::IndexOf($dex,[byte]0,$start)
    if($end -lt $start){throw 'Truncated DEX name'}
    $class=[Text.Encoding]::UTF8.GetString($dex,$start,($end-$start))
    if($class.StartsWith('L'+$other.Replace('.','/')+'/') -or ($Beta -and $class.StartsWith('Llocal/delta/maatest/'))){throw 'Other application namespace found'}
    [void]$classes.Add($class)
}
& "$PSScriptRoot/Test-MaaSources.ps1"
$index=Get-Content -LiteralPath "$root/docs/MaaSources.json" -Raw|ConvertFrom-Json
$prefix=$package.Replace('.','/')
$required=@("$prefix/Main","$prefix/CompatService","$prefix/PatrolService","$prefix/AppUpdates",
    "$prefix/RecognitionResources","$prefix/ResourcePack","$prefix/ResourceUpdates","$prefix/ResourcePanel","$prefix/SeasonData","$prefix/GameData","$prefix/ResourceMirrors",
    "$prefix/LegacyVision","$prefix/LegacyOcr","$prefix/EventNotice","$prefix/MaaInput","$prefix/DisplayUse","$prefix/GestureData","$prefix/ScreenPower",
    "$prefix/ScreenService","$prefix/PatrolHandoff","$prefix/WaitWake","$prefix/WakeGuard","$prefix/WakeEntry","$prefix/GameFrames","$prefix/CollectTask",'kotlin/jvm/internal/Intrinsics','kotlinx/coroutines/BuildersKt')
if($classes.Contains("L$prefix/AppUpdates`$Result;") -eq $local){throw 'Mismatched update channel'}
$required+=@($index.files|ForEach-Object {
    $name=$_.path.Substring(4) -replace '\.(kt|java)$',''
    if($name.EndsWith('/ProcessSpawner')){$name=$name.Replace('/ProcessSpawner','/SpawnHandle')}
    if($name.EndsWith('/Polling')){$name+='Kt'}
    $name
})
if($classes.Contains("Lcom/aliothmoon/maafw/remote/internal/ActivityCommands;")){throw "Legacy activity transport found"}
foreach($obsolete in 'DisplaySession','IndependentProcess','ServerLease','RootBootstrap','ScreenCompat$Factory','GestureUnlock$Parser'){
    if($classes.Contains("L$prefix/$obsolete;")){throw "Obsolete runtime class: $obsolete"}
}
$engine=@('onnxruntime','delta_ocr','delta_worker')
$expectedLibs=@($engine|ForEach-Object{"lib/arm64-v8a/lib$_.so"})
$actualLibs=@($after|Where-Object {$_ -cmatch '^lib/'}|ForEach-Object {($_ -split ' ')[0]})
if(Compare-Object $expectedLibs $actualLibs -CaseSensitive){throw 'Unexpected or missing native library'}
foreach($item in (Get-Content "$root/tools/assets.json" -Raw|ConvertFrom-Json)){
    if("assets/$($item.name) $($item.sha256)" -notin $after){throw "Wrong asset: $($item.name)"}
}
if($after -match '^assets/event_(left|right)\.png '){throw 'Retired template'}
foreach($old in 'ResourcePackager','MirrorChecks','ResourceChecks','LocalRelease','ReconnectPrompt','RecipeNames','Scenes','DisplayOccupancy','FeedbackReport'){
    if($classes.Contains("L$prefix/$old;")){throw "Unexpected class: $old"}
}
$required+=@("$prefix/MaaReader","$prefix/MaaCycle","$prefix/CraftTaskHost","$prefix/ManualRecipes","$prefix/GameScript","$prefix/ScriptModule")
$required+=@("Script","ScriptHost","RoundReport","CraftPlan","OcrModel"|ForEach-Object{"local/delta/bridge/$_"})
foreach($name in $required){if(!$classes.Contains("L$name;")){throw "Missing DEX class: $name"}}
$kind=if($local){'V3 local, identical payload'}else{'unsigned App'}
"PASS $package $version ($code) $label arm64-v8a aligned, $kind entries=$($after.Count)"
"PASS provider isolation, notices, DEX class definitions=$count required=$($required.Count) Maa runtime files=$($index.files.Count)"
"SHA256 $((Get-FileHash -LiteralPath $apkPath).Hash)"
