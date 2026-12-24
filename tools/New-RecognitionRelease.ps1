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
    [string]$SigningStore,
    [string]$SigningAlias,
    [string]$Work=(Join-Path $env:TEMP ('resource-pack-'+[guid]::NewGuid()))
)
$ErrorActionPreference='Stop'
if($Version -le 0 -or $MinApkCode -le 0 -or $MinApkCode -gt $MaxApkCode){throw 'Invalid version range'}
if(Test-Path -LiteralPath $OutputDirectory){throw 'Use a fresh output directory'}
if(Test-Path -LiteralPath $Work){throw 'Use a fresh compilation directory'}
$src=Join-Path $PSScriptRoot '../src/local/delta/collector'
$dictionaryPath=(Resolve-Path -LiteralPath $Dictionary).Path
$outputPath=$ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputDirectory)
$parent=[IO.Path]::GetDirectoryName($outputPath)
if(!(Test-Path -LiteralPath $parent -PathType Container)){throw 'Create the output parent first'}
$classes=(New-Item -ItemType Directory -Path $Work).FullName
"Test pack compiler directory $classes"
$files='SeasonData','GameData','ResourceJson','ResourcePack','WarehouseTerms' | ForEach-Object {Join-Path $src "$_.java"}
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $classes @files "$PSScriptRoot/ResourcePackager.java"
if($LASTEXITCODE){throw 'Packager compilation failed'}
$signing=@()
if($SigningStore -or $SigningAlias){
    if(!$SigningStore -or !$SigningAlias){throw 'Supply both a dedicated resource PKCS12 and its alias'}
    $signing=@((Resolve-Path -LiteralPath $SigningStore).Path,$SigningAlias)
}
& "$Jdk/bin/java.exe" "-Djava.io.tmpdir=$classes" '-Dfile.encoding=UTF-8' -cp $classes local.delta.collector.ResourcePackager $dictionaryPath $Version $MinApkCode $MaxApkCode $Notes $outputPath @signing
if($LASTEXITCODE){throw 'Test pack failed validation or could not be written'}
"Offline resources $outputPath"
