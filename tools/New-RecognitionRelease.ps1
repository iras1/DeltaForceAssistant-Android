#requires -Version 7.2
# Offline packaging only. No upload. The default creates a throwaway test signature.
param(
    [Parameter(Mandatory)][string]$Jdk,
    [Parameter(Mandatory)][string]$Dictionary,
    [Parameter(Mandatory)][long]$Version,
    [Parameter(Mandatory)][long]$MinApkCode,
    [Parameter(Mandatory)][long]$MaxApkCode,
    [Parameter(Mandatory)][string]$Notes,
    [Parameter(Mandatory)][string]$OutputDirectory,
    [string]$Script,
    [string]$Pictures,
    [string]$Previous,
    [string]$SigningStore,
    [string]$SigningAlias,
    [string]$Work=(Join-Path $env:TEMP ('resource-pack-'+[guid]::NewGuid()))
)
$ErrorActionPreference='Stop'
if($Version -le 0 -or $MinApkCode -le 0 -or $MinApkCode -gt $MaxApkCode){throw 'Invalid version range'}
if(Test-Path -LiteralPath $OutputDirectory){throw 'Use a fresh output directory'}
if(Test-Path -LiteralPath $Work){throw 'Use a fresh compilation directory'}
$root=Split-Path $PSScriptRoot
$src=Join-Path $root 'src/local/delta/collector'
$dictionaryPath=(Resolve-Path -LiteralPath $Dictionary).Path
$outputPath=$ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputDirectory)
$parent=[IO.Path]::GetDirectoryName($outputPath)
if(!(Test-Path -LiteralPath $parent -PathType Container)){throw 'Create the output parent first'}
$classes=(New-Item -ItemType Directory -Path $Work).FullName
"Pack compiler directory $classes"
$content=(New-Item -ItemType Directory -Path "$classes/content").FullName
Copy-Item -LiteralPath $dictionaryPath -Destination "$content/game-data.json"
if($Script){
    # A later APK brings its own newer script. An older module must never replace it.
    $code=[long]([regex]::Match((Get-Content -LiteralPath "$root/AndroidManifest.xml" -Raw),'android:versionCode="(\d+)"').Groups[1].Value)
    if(!$code -or $MaxApkCode -gt $code){throw "A script can only cover APK codes up to $code"}
    Copy-Item -LiteralPath $Script -Destination "$content/classes.dex"
}
if($Pictures){
    $assets=(New-Item -ItemType Directory -Path "$content/assets").FullName
    foreach($item in Get-ChildItem -LiteralPath $Pictures -File){
        if($item.Extension -notin '.png','.json','.txt'){throw "Unexpected resource: $($item.Name)"}
        if(!(Test-Path -LiteralPath "$root/assets/$($item.Name)")){Write-Warning "$($item.Name) is new. Only a script that asks for it will use it."}
        Copy-Item -LiteralPath $item.FullName -Destination $assets
    }
}
$files='SeasonData','GameData','ResourceJson','ResourcePack','WarehouseTerms' | ForEach-Object {Join-Path $src "$_.java"}
# The interface number comes from ScriptHost. Its Android types are not needed here.
$api=[regex]::Match((Get-Content -LiteralPath "$root/src/local/delta/bridge/ScriptHost.java" -Raw),'int API=(\d+);').Groups[1].Value
if(!$api){throw 'Missing script API number'}
[void](New-Item -ItemType Directory -Path "$classes/bridge")
[IO.File]::WriteAllText("$classes/bridge/ScriptHost.java","package local.delta.bridge;`npublic interface ScriptHost {int API=$api;}`n")
& "$Jdk/bin/javac.exe" --release 9 -encoding UTF-8 -d $classes @files "$classes/bridge/ScriptHost.java" "$PSScriptRoot/ResourcePackager.java"
if($LASTEXITCODE){throw 'Packager compilation failed'}
$signing=@()
if($SigningStore -or $SigningAlias){
    if(!$SigningStore -or !$SigningAlias){throw 'Supply both a dedicated resource PKCS12 and its alias'}
    $signing=@((Resolve-Path -LiteralPath $SigningStore).Path,$SigningAlias)
}
& "$Jdk/bin/java.exe" "-Djava.io.tmpdir=$classes" '-Dfile.encoding=UTF-8' -cp $classes local.delta.collector.ResourcePackager $content $Version $MinApkCode $MaxApkCode $Notes $outputPath @signing
if($LASTEXITCODE){throw 'Pack failed validation or could not be written'}

function Get-Entries([string]$File){
    $list=@{}
    if(!$File){return $list}
    $zip=[IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $File).Path)
    try{
        foreach($entry in $zip.Entries){
            $stream=$entry.Open();$copy=[IO.MemoryStream]::new()
            try{$stream.CopyTo($copy);$list[$entry.FullName]=$copy.ToArray()}finally{$stream.Dispose();$copy.Dispose()}
        }
    }finally{$zip.Dispose()}
    return $list
}
function Get-Mark([byte[]]$Data){[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($Data)).Substring(0,12)}
$old=Get-Entries $Previous
$new=Get-Entries "$outputPath/releases/download/resources-v$Version/script.zip"
"适用 APK 版本号 $MinApkCode 至 $MaxApkCode，接口 $api，与$(if($Previous){'上一包'}else{'安装包内置内容'})相比："
foreach($name in @($old.Keys)+@($new.Keys) | Sort-Object -Unique){
    if($name -ceq 'game-data.json'){
        $before=if($old.Contains($name)){[Text.Encoding]::UTF8.GetString($old[$name]) | ConvertFrom-Json -AsHashtable}else{@{additionalTerms=@()}}
        $after=[Text.Encoding]::UTF8.GetString($new[$name]) | ConvertFrom-Json -AsHashtable
        foreach($field in @($before.Keys)+@($after.Keys) | Sort-Object -Unique){
            $a=ConvertTo-Json $before[$field] -Compress -Depth 5
            $b=ConvertTo-Json $after[$field] -Compress -Depth 5
            if($a -cne $b){"  数据 ${field}：$a 改为 $b"}
        }
    }elseif(!$new.Contains($name)){"  移除 $name，恢复安装包内置的"}
    elseif(!$old.Contains($name)){"  新增 $name $($new[$name].Length) 字节 $(Get-Mark $new[$name])"}
    elseif((Get-Mark $old[$name]) -cne (Get-Mark $new[$name])){"  修改 $name $(Get-Mark $old[$name]) 改为 $(Get-Mark $new[$name])"}
}
"Offline resources $outputPath"
