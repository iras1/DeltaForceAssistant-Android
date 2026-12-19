param([Parameter(Mandatory)][string]$Jdk,[Parameter(Mandatory)][string]$Work)
$ErrorActionPreference='Stop'
$null=New-Item -ItemType Directory -Force $Work
$src="$PSScriptRoot/../src/local/delta/collector"
foreach($name in 'GameAudio','RoundSound','GameCurve'){
    $source=Get-Content "$src/$name.java" -Raw
    $source=$source -replace '(?m)^import android.*;', ''
    $source=$source.Replace('android.media.IAudioService','local.delta.collector.IAudioService').Replace('android.os.ServiceManager','local.delta.collector.ServiceManager').Replace('android.os.DeadObjectException','DeadObjectException')
    Set-Content "$Work/$name.java" $source
}
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $Work "$src/GameGain.java" "$Work/GameAudio.java" "$Work/RoundSound.java" "$Work/GameCurve.java" "$PSScriptRoot/GameAudioChecks.java"
if($LASTEXITCODE){throw 'game audio compile'}
& "$Jdk/bin/java.exe" -cp $Work local.delta.collector.GameAudioChecks
if($LASTEXITCODE){throw 'game audio replay'}
$main=Get-Content "$src/Main.java" -Raw
if(($main -split 'refreshGameAudio\(\);').Count -ne 4 -or $main -notmatch 'getBoolean\(RoundAudio.KEY,true\)\)roundSound.start' -or $main -notmatch 'void endRound\(\)\{\s*roundSound.stop\(\);'){throw 'round hooks'}
'PASS native, virtual, collect, preference and endRound wiring (source check)'
