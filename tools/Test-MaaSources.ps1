#requires -Version 7.2
# Checks this source snapshot. Optionally match every upstream object to a local Git repository.
param([string]$UpstreamGit)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$index=Get-Content -LiteralPath "$root/docs/MaaSources.json" -Raw | ConvertFrom-Json
if($index.commit -cne '66ba63ed6f7beb5bfaa712737f8a30715388c227'){throw 'Unexpected MaaFwApp revision'}
if($index.assistantBase -cne '7721b12e9cbc4410509fe3ee590084058e7686c2' -or
   $index.repository -cne 'https://github.com/Aliothmoon/MaaFwApp' -or
   $index.license -cne 'AGPL-3.0'){throw 'Unexpected source identity'}
$tree=@(Get-ChildItem -LiteralPath "$root/maa" -Recurse -File | ForEach-Object {
    [IO.Path]::GetRelativePath($root,$_.FullName).Replace('\','/')
})
if(Compare-Object $tree @($index.files.path) -CaseSensitive){throw 'Unlisted or missing Maa file'}
$counts=@{verbatim=0;adapted=0;local=0}
$objects=[Collections.Generic.HashSet[string]]::new()
foreach($item in $index.files){
    if($item.path -cnotmatch '^maa/com/aliothmoon/maafw/[a-zA-Z0-9_/]+\.(kt|java)$' -or !$counts.ContainsKey($item.kind)){throw 'Invalid source record'}
    $target=Join-Path $root $item.path
    if((Get-FileHash -LiteralPath $target).Hash -ne $item.sha256){throw "Changed file: $($item.path)"}
    $counts[$item.kind]++
    if(($item.kind -eq 'local') -ne ($item.upstream.Count -eq 0)){throw "Invalid origin: $($item.path)"}
    if($item.kind -eq 'verbatim' -and ($item.upstream.Count -ne 1 -or $item.upstream[0].sha256 -ne $item.sha256)){throw 'Changed upstream source'}
    if($item.kind -eq 'adapted' -and !(Get-Content -LiteralPath $target -TotalCount 1).StartsWith('// Adapted 2026-12-21')){throw 'Missing change notice'}
    $seen=[Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach($origin in $item.upstream){
        if(!$seen.Add($origin.path)){throw "Duplicate origin: $($origin.path)"}
        if($origin.path -cnotmatch '^app/src/main/(java/com/aliothmoon/maafw/[a-zA-Z0-9_/]+\.(kt|java)|native/bridge_(capture|frame_buffer|preview)\.cpp)$' -or $origin.blob -cnotmatch '^[a-f0-9]{40}$' -or $origin.sha256 -cnotmatch '^[a-f0-9]{64}$'){throw 'Invalid upstream record'}
        [void]$objects.Add($origin.blob)
        if(!$UpstreamGit){continue}
        $blob=git --no-optional-locks -C $UpstreamGit rev-parse --verify "$($index.commit):$($origin.path)"
        if($LASTEXITCODE -ne 0 -or $blob -cne $origin.blob){throw "Wrong upstream object: $($origin.path)"}
        $process=[Diagnostics.Process]::new()
        try{
            $process.StartInfo.FileName='git'
            $process.StartInfo.UseShellExecute=$false
            $process.StartInfo.CreateNoWindow=$true
            $process.StartInfo.RedirectStandardOutput=$true
            foreach($arg in @('--no-optional-locks','-C',$UpstreamGit,'cat-file','blob',$blob)){[void]$process.StartInfo.ArgumentList.Add($arg)}
            [void]$process.Start()
            $sha=(Get-FileHash -InputStream $process.StandardOutput.BaseStream).Hash
            $process.WaitForExit()
            if($process.ExitCode -or $sha -ne $origin.sha256){throw "Upstream hash mismatch: $($origin.path)"}
        } finally {$process.Dispose()}
    }
}
"PASS source files=$($tree.Count) verbatim=$($counts.verbatim) adapted=$($counts.adapted) local=$($counts.local) upstreamObjects=$($objects.Count) gitVerified=$([bool]$UpstreamGit)"
