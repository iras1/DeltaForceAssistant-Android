param([Parameter(Mandatory)][string]$Jdk)
$ErrorActionPreference = 'Stop'
$src = Join-Path $PSScriptRoot '../src/local/delta/collector'
$dest = Join-Path $env:TEMP ('df-market-' + [guid]::NewGuid())
New-Item -ItemType Directory -Path $dest | Out-Null
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $dest "$src/MarketGate.java" "$src/MarketFiles.java" "$PSScriptRoot/MarketChecks.java"
if ($LASTEXITCODE) { throw 'Market checks failed to compile' }
& "$Jdk/bin/java.exe" -cp $dest local.delta.collector.MarketChecks
if ($LASTEXITCODE) { throw 'Market checks failed' }
