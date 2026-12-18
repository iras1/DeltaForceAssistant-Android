#requires -Version 7.2
# 依赖版本及文件哈希见同目录的 dependencies.json。
[CmdletBinding()]
param([Parameter(Mandatory)][string]$Cache,[switch]$Offline)
$ErrorActionPreference='Stop'
$cachePath=[IO.Directory]::CreateDirectory($ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Cache)).FullName
$lock=Get-Content -Raw -LiteralPath "$PSScriptRoot/dependencies.json" | ConvertFrom-Json
foreach($item in $lock){
    if($item.name -notmatch '^[a-z-]+\.(aar|zip)$' -or $item.url -notmatch '^https://(repo\.maven\.apache\.org|jitpack\.io)/'){ throw 'Invalid dependency entry' }
    $path=Join-Path $cachePath $item.name
    if(!(Test-Path -LiteralPath $path)){
        if($Offline){throw "Missing archive: $($item.name)"}
        $part="$path.$([guid]::NewGuid()).partial"
        Invoke-WebRequest -Uri $item.url -OutFile $part -TimeoutSec 180
        if((Get-FileHash -LiteralPath $part).Hash -ne $item.sha256){throw "Download SHA256 mismatch: $($item.name)"}
        [IO.File]::Move($part,$path)
    }
    if((Get-FileHash -LiteralPath $path).Hash -ne $item.sha256){throw "Cache SHA256 mismatch: $($item.name)"}
    Write-Host "SHA256 OK $($item.name)"
}
