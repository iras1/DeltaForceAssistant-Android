# Offline policy and storage tests. Never run the game or send input.
param([Parameter(Mandatory)][string]$Jdk,[Parameter(Mandatory)][string]$Platform)
$ErrorActionPreference='Stop'
if(!$env:DF_JSON_JAR){throw 'Set DF_JSON_JAR to org.json:json:20240303, or run tools/Test-MaaRuntime.ps1'}
$src=Join-Path $PSScriptRoot '../src/local/delta/collector'
$dest=New-Item -ItemType Directory -Path (Join-Path $env:TEMP ('df-collector-test-'+[guid]::NewGuid()))
$cp="$dest;$env:DF_JSON_JAR;$Platform/android.jar"
$files=@(Get-ChildItem -LiteralPath "$PSScriptRoot/collector" -Filter '*.java' -File).FullName
$files+=@("$PSScriptRoot/AmmoNamesTest.java","$PSScriptRoot/reference/RecipeNames.java")
$files+=@(('SeasonData','GameData','ResourceJson','WarehouseTerms','CraftFlow','CraftPass','CraftView','EntryFlow','EntryMap','FinishWait','InputResult','LinkGate','LocateOverrides','OverviewSync','PaymentCheck','Pending','PreviewLink','RecipeSearch','RefillCheck','RetryAim','Round','RoundTerms','StartCheck','Summary','WarehouseRoute','WarehouseSort','Waits','RecipeView','HudGeometry','LoginTiming','DailyExclusions','ExactRecipe','PriceChange','ImageSearch','PaymentDialog','StationBudget','HaffEvidence','CraftSettings','CraftBudget','ManualRecipes','RecipeAccess','AmmoNames','StationStatus','StationLevel','Production','MarketGate','ProfitPlan','BatchIncome','HudFrame','HaffBalance','GameArea','FlowRecovery')|ForEach-Object{"$src/$_.java"})
& "$Jdk/bin/javac.exe" '-J-Duser.language=en' --release 8 -encoding UTF-8 -cp $cp -d $dest @files
if($LASTEXITCODE){throw 'Collector test compilation failed'}
& "$Jdk/bin/java.exe" '-Dfile.encoding=UTF-8' -cp $cp local.delta.collector.LocateChecks "$PSScriptRoot/../assets/maa_claims.json"
if($LASTEXITCODE){throw 'LocateChecks failed'}
& "$Jdk/bin/java.exe" '-Dfile.encoding=UTF-8' -cp $cp local.delta.collector.OverlayChecks "$PSScriptRoot/resources/season.json"
if($LASTEXITCODE){throw 'Overlay checks failed'}
$catalog=Get-Content "$PSScriptRoot/../assets/recipes.json" -Raw|ConvertFrom-Json
$rows=foreach($station in 'tech','work','medical','armor'){
    foreach($item in $catalog.$station){"$station`t$item"}
}
[IO.File]::WriteAllLines("$dest/catalog.tsv",[string[]]$rows,[Text.UTF8Encoding]::new($false))
foreach($test in 'PolicyTest','FlowWaitTest','EntryTest','HandoffTest','CraftTest','CraftFlowTest','CraftSettingsTest','OverviewSyncTest','WarehouseRouteTest','PreviewLinkTest','ManualRecipesChecks','AmmoNamesTest','AmmoMigrationChecks','IncomeChecks','NameChecks'){
    & "$Jdk/bin/java.exe" '-Dfile.encoding=UTF-8' -cp $cp "local.delta.collector.$test" "$dest/catalog.tsv"
    if($LASTEXITCODE){throw "Failed $test"}
}
