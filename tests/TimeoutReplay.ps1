param([Parameter(Mandatory)][string]$Jdk,[Parameter(Mandatory)][string]$Work)
# Real Main retry methods and history logic, fake wall clock, game owner, Android and notification sinks.
$ErrorActionPreference='Stop'
$null=New-Item -ItemType Directory -Force $Work
$src="$PSScriptRoot/../src/local/delta/collector"
$main=Get-Content "$src/Main.java" -Raw
$from=$main.IndexOf('private boolean scheduleRoundRetry(')
$until=$main.IndexOf('private boolean scheduleNext(')
if($from -lt 0 -or $until -le $from){throw 'Retry hooks not found'}
$retry=$main.Substring($from,$until-$from)
foreach($name in 'LoginTiming','PatrolHistory'){
    $code=Get-Content "$src/$name.java" -Raw
    $code=$code -replace '(?m)^import .*;', ''
    $code=$code.Replace('SharedPreferences.Editor','SharedPreferences').Replace('android.os.Process.','FakeProcess.').Replace('System.currentTimeMillis()', 'RetryReplay.clock')
    if($name -eq 'PatrolHistory'){$code=$code.Replace('INTERRUPTION','PatrolAlarmReceiver.INTERRUPTION')}
    Set-Content "$Work/$name.java" $code
}
$fixture=Get-Content "$PSScriptRoot/lifecycle/RetryReplay.java.in" -Raw
Set-Content "$Work/RetryReplay.java" $fixture.Replace('/* methods */',$retry.Replace('System.currentTimeMillis()', 'clock'))
& "$Jdk/bin/javac.exe" --release 17 -encoding UTF-8 -d $Work "$Work/RetryReplay.java" "$Work/PatrolHistory.java" "$Work/LoginTiming.java" "$src/PatrolState.java" "$src/DailyExclusions.java"
if($LASTEXITCODE){throw 'Retry replay compile'}
& "$Jdk/bin/java.exe" '-Duser.timezone=UTC' -cp $Work local.delta.collector.RetryReplay
if($LASTEXITCODE){throw 'Retry replay failure'}
