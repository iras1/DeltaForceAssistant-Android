#requires -Version 7.2
# Called after linking. Transform only a fresh build's copies of the pinned MAA 6.0.0 archive.
param(
    [Parameter(Mandatory)][string]$Stage,
    [Parameter(Mandatory)][ValidateSet('arm64-v8a')][string]$Abi,
    [Parameter(Mandatory)][string]$StripPath
)
$ErrorActionPreference='Stop'
$exe=(Get-Item -LiteralPath $StripPath -ErrorAction Stop).FullName
$tool=(Get-FileHash -LiteralPath $exe).Hash
$r27d='D447C62E67E8DBF6B445E6628F8D9D29EDE9C7079D9852D1838BCA7A60E3F6F0'
if($tool -ne $r27d){ throw 'Use the Windows NDK r27d llvm-strip.exe' }
$dir=Get-Item -LiteralPath $Stage
if($dir.Name -notmatch '^delta-apk-[0-9a-f-]{36}$' -or $dir.Parent.FullName -ne (Get-Item -LiteralPath $env:TEMP).FullName){
    throw 'Expected the temporary directory created by build.ps1'
}
$lib=Join-Path $dir.FullName "lib/$Abi"
foreach($folder in $dir.FullName,"$Stage/lib",$lib){
    if((Get-Item -LiteralPath $folder).Attributes -band [IO.FileAttributes]::ReparsePoint){throw 'Unexpected link in build directory'}
}
$names=@('libMaaFramework.so','libMaaUtils.so','libMaaControlUnit.so','libMaaCustomControlUnit.so','libc++_shared.so')
$lock=Get-Content -LiteralPath "$PSScriptRoot/native-size.json" -Raw | ConvertFrom-Json -AsHashtable
$pending=New-Item -ItemType Directory -Path "$Stage/stripped"
Write-Host "NativeSize Slim tool=$tool"
foreach($name in $names){
    $src=Join-Path $lib $name
    $dest=Join-Path $pending.FullName $name
    if((Get-Item -LiteralPath $src).Attributes -band [IO.FileAttributes]::ReparsePoint){throw "Unexpected native link: $name"}
    $before=Get-FileHash -LiteralPath $src
    if($before.Hash -cne $lock[$name].original){ throw "Unexpected native input: $name" }
    $expected=$lock[$name].unneeded
    & $exe '--strip-unneeded' '-o' $dest $src
    if($LASTEXITCODE){ throw "llvm-strip failed: $name" }
    $after=Get-FileHash -LiteralPath $dest
    if($after.Hash -cne $expected){ throw "Unexpected native output: $name" }
    Write-Host "$name $($before.Hash) -> $($after.Hash)"
}
# Every candidate is verified before replacing any temporary input. Never edit the archive.
foreach($name in $names){ [IO.File]::Move((Join-Path $pending.FullName $name),(Join-Path $lib $name),$true) }
