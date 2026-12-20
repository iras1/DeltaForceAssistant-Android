param(
    [Parameter(Mandatory)][string]$Jdk,
    [Parameter(Mandatory)][string]$Platform
)
# Offline controller replay. The doubles inside collector/ must never go into the application.
$ErrorActionPreference = 'Stop'
$src = Join-Path $PSScriptRoot '../src/local/delta/collector'
$dest = Join-Path $env:TEMP ('df-collector-test-' + [guid]::NewGuid())
New-Item -ItemType Directory -Path $dest | Out-Null
$files = @(
    'HaffBalance','HaffEvidence','CollectTask','PaymentDialog','PriceChange','FlowRecovery','GameArea','HudFrame','ImageSearch',
    'DebugStore','IncidentPolicy','TaskTrace','StationBudget','StationLevel',
    'StationStatus','RecipeAccess','RecipeNames','AmmoNames','ExactRecipe','RecipeView','MarketGate','ProfitPlan','BatchIncome'
) | ForEach-Object { Join-Path $src "$_.java" }
$fixtures = Get-ChildItem -LiteralPath "$PSScriptRoot/collector" -Filter '*.java' -File
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -cp "$Platform/android.jar" -d $dest $files $fixtures.FullName "$PSScriptRoot/AmmoNamesTest.java"
if ($LASTEXITCODE) { throw 'Collector checks failed to compile' }
$cp = $dest + [IO.Path]::PathSeparator + "$Platform/android.jar"
& "$Jdk/bin/java.exe" '-Dfile.encoding=UTF-8' -cp $cp local.delta.collector.CollectorChecks
if ($LASTEXITCODE) { throw 'Collector checks failed' }
& "$Jdk/bin/java.exe" -cp $cp local.delta.collector.AmmoNamesTest
if ($LASTEXITCODE) { throw 'Ammo checks failed' }
if ($env:DF_JSON_JAR) {
    & "$Jdk/bin/java.exe" -cp "$env:DF_JSON_JAR;$cp" local.delta.collector.AmmoMigrationChecks
    if ($LASTEXITCODE) { throw 'Migration checks failed' }
    & "$Jdk/bin/java.exe" '-Dfile.encoding=UTF-8' -cp "$env:DF_JSON_JAR;$cp" local.delta.collector.IncomeChecks
    if ($LASTEXITCODE) { throw 'Income checks failed' }
} else { Write-Warning 'SKIP AmmoMigrationChecks and IncomeChecks (set DF_JSON_JAR to org.json:json:20240303)' }
$catalog = Get-Content -LiteralPath "$PSScriptRoot/../assets/recipes.json" -Raw -Encoding utf8 | ConvertFrom-Json
$rows = foreach($station in 'tech','work','medical','armor'){
    foreach($item in $catalog.$station){ "$station`t$item" }
}
[IO.File]::WriteAllLines("$dest/catalog.tsv",[string[]]$rows,[Text.UTF8Encoding]::new($false))
& "$Jdk/bin/java.exe" '-Dfile.encoding=UTF-8' -cp $cp local.delta.collector.NameChecks "$dest/catalog.tsv"
if ($LASTEXITCODE) { throw 'Name checks failed' }
