#requires -Version 7.2
param([Parameter(Mandatory)][string]$Cache,[switch]$Offline)
$ErrorActionPreference='Stop'
$cachePath=[IO.Directory]::CreateDirectory($ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Cache)).FullName
$lock=Get-Content -Raw -LiteralPath "$PSScriptRoot/kotlin.json" | ConvertFrom-Json
$files=foreach($item in $lock){
    if($item.name -notmatch '^[a-z0-9.-]+\.jar$' -or $item.url -notmatch '^https://(repo\.maven\.apache\.org/maven2/org/jetbrains[x]?/|dl\.google\.com/dl/android/maven2/(com/android/tools/r8|androidx/annotation)/)' -or !$item.url.EndsWith('/'+$item.name) -or $item.sha256 -notmatch '^[0-9a-f]{64}$'){throw 'Invalid Kotlin dependency entry'}
    $path=Join-Path $cachePath $item.name
    if(!(Test-Path -LiteralPath $path)){
        if($Offline){throw "Missing compiler input: $($item.name)"}
        $part="$path.$([guid]::NewGuid()).partial"
        Invoke-WebRequest -Uri $item.url -OutFile $part -TimeoutSec 300
        if((Get-FileHash -LiteralPath $part).Hash -ne $item.sha256){throw "Kotlin download SHA256 mismatch: $($item.name)"}
        [IO.File]::Move($part,$path)
    }
    if((Get-FileHash -LiteralPath $path).Hash -ne $item.sha256){throw "Kotlin cache SHA256 mismatch: $($item.name)"}
    $path
}
$stdlib=@($files|Where-Object { [IO.Path]::GetFileName($_) -ceq 'kotlin-stdlib-2.3.21.jar' })
if($stdlib.Count -ne 1){throw 'Missing locked Kotlin stdlib'}
$compilerFiles=@($files|Where-Object { [IO.Path]::GetFileName($_) -notmatch '^(annotation-jvm|r8)-' })
[pscustomobject]@{D8=(Join-Path $cachePath 'r8-9.2.41.jar'); Annotations=(Join-Path $cachePath 'annotation-jvm-1.9.1.jar'); Classpath=$compilerFiles -join ';'; Stdlib=$stdlib[0]; Coroutines=(Join-Path $cachePath "kotlinx-coroutines-core-jvm-1.8.0.jar")}
