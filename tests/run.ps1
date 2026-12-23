param(
    [Parameter(Mandatory)][string]$Jdk,
    [Parameter(Mandatory)][string]$Platform,
    [Parameter(Mandatory)][string]$BuildTools,
    [Parameter(Mandatory)][string]$Adb,
    [string[]]$PosterFrames=@(),
    [string[]]$OtherFrames=@(),
    [switch]$PlanOnly
)
# Runs pure planning and production tests on one authorized device. Uses no app data.
$ErrorActionPreference = 'Stop'
$p = Join-Path $PSScriptRoot '../src/local/delta/collector'
$dest = Join-Path $env:TEMP ('df-checks-' + [guid]::NewGuid())
New-Item -Type Directory "$dest/classes" | Out-Null
& "$Jdk/bin/javac.exe" -source 8 -target 8 -encoding UTF-8 -bootclasspath "$Platform/android.jar;$BuildTools/core-lambda-stubs.jar" -d "$dest/classes" "$p/StationBudget.java" "$p/RunLog.java" "$p/StationLevel.java" "$p/StationStatus.java" "$p/Webhook.java" "$p/PushChannel.java" "$p/Smtp.java" "$p/MarketGate.java" "$p/AmmoNames.java" "$p/ProfitPlan.java" "$PSScriptRoot/reference/FeedbackReport.java" "$p/IncidentArchive.java" "$p/IncidentPolicy.java" "$p/GameArea.java" "$p/ImageSearch.java" "$p/HudGeometry.java" "$p/HudFrame.java" "$p/FlowRecovery.java" "$PSScriptRoot/GeometryChecks.java" "$p/RoundLockPolicy.java" "$p/LoginTiming.java" "$p/ControlAccess.java" "$p/RecipeAccess.java" "$p/Production.java" "$p/TaskPlan.java" "$p/DailyExclusions.java" "$p/WakeSecret.java" "$PSScriptRoot/PlanChecks.java" "$p/NativeCapture.java" "$p/NativeLayers.java" "$PSScriptRoot/NativeScreenChecks.java" "$PSScriptRoot/reference/ReconnectPrompt.java" "$PSScriptRoot/reference/EventNotice.java" "$PSScriptRoot/EventChecks.java"
if ($LASTEXITCODE) { throw 'javac failed' }
& "$Jdk/bin/jar.exe" cf "$dest/check.jar" -C "$dest/classes" .
if ($LASTEXITCODE) { throw 'jar failed' }
& "$Jdk/bin/java.exe" -cp "$BuildTools/lib/d8.jar" com.android.tools.r8.D8 --min-api 30 --lib "$Platform/android.jar" --output "$dest/checks.zip" "$dest/check.jar"
if ($LASTEXITCODE) { throw 'd8 failed' }
$remote = '/data/local/tmp/df-checks-' + [guid]::NewGuid() + '.zip'
& $Adb push "$dest/checks.zip" $remote
if ($LASTEXITCODE) { throw 'adb push failed' }
$images=@()
try {
    & $Adb shell "chmod 444 $remote && CLASSPATH=$remote app_process /system/bin local.delta.collector.PlanChecks"
    if ($LASTEXITCODE) { throw 'PlanChecks failed' }
    if ($PlanOnly) { return }
    & $Adb shell "CLASSPATH=$remote app_process /system/bin local.delta.collector.GeometryChecks"
    if ($LASTEXITCODE) { throw 'GeometryChecks failed' }
    & $Adb shell "CLASSPATH=$remote app_process /system/bin local.delta.collector.NativeScreenChecks"
    if ($LASTEXITCODE) { throw 'NativeScreenChecks failed' }
    $templates=@('event_close','event_left','event_right','disconnect_prompt','reconnect_button') | ForEach-Object {Join-Path $PSScriptRoot "reference/$_.png"}
    foreach($file in @($templates)+$PosterFrames+$OtherFrames){
        $type=if($PosterFrames -contains $file){'poster'}else{'other'}
        $image="$remote-$($images.Count)-$type.png"
        $images+=$image
        & $Adb push $file $image | Out-Null
        if ($LASTEXITCODE) { throw 'image push failed' }
    }
    & $Adb shell "CLASSPATH=$remote app_process /system/bin local.delta.collector.EventChecks $($images -join ' ')"
    if ($LASTEXITCODE) { throw 'EventChecks failed' }
} finally {
    foreach($image in $images){ & $Adb shell unlink $image }
    & $Adb shell unlink $remote
}
