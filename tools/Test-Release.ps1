#requires -Version 7.2
# Verify a signed file against the unsigned build. Never sign or upload anything.
param(
    [Parameter(Mandatory)][string]$Jdk,
    [Parameter(Mandatory)][string]$BuildTools,
    [Parameter(Mandatory)][string]$Unsigned,
    [Parameter(Mandatory)][string]$Signed,
    [Parameter(Mandatory)][ValidatePattern('^[a-fA-F0-9]{64}$')][string]$ExpectedCertSha256
)
$ErrorActionPreference='Stop'
$Unsigned=(Resolve-Path -LiteralPath $Unsigned).Path
$Signed=(Resolve-Path -LiteralPath $Signed).Path
$certs=& "$Jdk/bin/java.exe" -jar "$BuildTools/lib/apksigner.jar" verify --verbose --print-certs $Signed
if($LASTEXITCODE){throw 'APK signature verification failed'}
$certs | Write-Output
$digests=@($certs | Where-Object {$_ -match '^Signer #\d+ certificate SHA-256 digest: '})
if($digests.Count -ne 1 -or ($digests[0] -split ': ')[-1] -ne $ExpectedCertSha256){throw 'Unexpected signing certificate'}
if($ExpectedCertSha256 -eq 'a5a9b356bf94bb471e6068723b8e7516bc7665222327bd07bd42222cd765c739' -or
   ($certs -match 'certificate DN: .*(Local Delta Collector|Android Debug)')){throw 'Test certificate not allowed'}
& "$BuildTools/zipalign.exe" -c 4 $Signed
if($LASTEXITCODE){throw 'Invalid alignment'}
[xml]$manifest=Get-Content -LiteralPath "$PSScriptRoot/../AndroidManifest.xml" -Raw
$id=$manifest.manifest.package
$code=$manifest.manifest.versionCode
$version=$manifest.manifest.versionName
$badging=& "$BuildTools/aapt.exe" dump badging $Signed
if($LASTEXITCODE -or !$badging[0].StartsWith("package: name='$id' versionCode='$code' versionName='$version' ") -or
    "native-code: 'arm64-v8a'" -notin $badging){throw 'Check package, version or ABI'}
function Get-EntryDigests([string]$File,[bool]$AllowSignatures){
    $zip=[IO.Compression.ZipFile]::OpenRead($File)
    try {
        $seen=@{}
        foreach($e in $zip.Entries){
            $name=$e.FullName
            if($seen.ContainsKey($name)){throw "Duplicate entry: $name"}
            $seen[$name]=$true
            if($AllowSignatures -and $name -match '^META-INF/(MANIFEST\.MF|[^/]+\.(SF|RSA|DSA|EC))$'){continue}
            $stream=$e.Open()
            try{"$name $((Get-FileHash -InputStream $stream).Hash)"}finally{$stream.Dispose()}
        }
    } finally {$zip.Dispose()}
}
$base=@(Get-EntryDigests $Unsigned $false)
$final=@(Get-EntryDigests $Signed $true)
if(Compare-Object $base $final -CaseSensitive){throw 'Signed APK differs from unsigned payload'}
$name="TeqinchuAssistant-$version-$code-arm64-v8a.apk"
if((Split-Path $Signed -Leaf) -cne $name){throw "Use filename $name"}
$sum=Join-Path (Split-Path $Signed) 'SHA256SUMS.txt'
$line=(Get-FileHash -LiteralPath $Signed).Hash.ToLowerInvariant()+"  $name"
$fs=[IO.File]::Open($sum,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write)
try{
    $bytes=[Text.Encoding]::ASCII.GetBytes($line+[char]10)
    $fs.Write($bytes,0,$bytes.Length)
}finally{$fs.Dispose()}
Write-Output $line
