# Only Android framework calls and command transport are simulated. Never starts an Android process.
param([Parameter(Mandatory)][string]$Jdk,[Parameter(Mandatory)][string]$Work)
$ErrorActionPreference='Stop'
if(Test-Path -LiteralPath $Work){throw 'Use a fresh activity test directory'}
[void][IO.Directory]::CreateDirectory($Work)
$base=Join-Path $PSScriptRoot '../maa/com/aliothmoon/maafw/remote/internal'
$ns='com.aliothmoon.maafw.remote.internal'
$service=Get-Content "$PSScriptRoot/../src/local/delta/collector/ScreenService.java" -Raw
function Read-DeltaMethod([string]$start,[string]$stop,[string]$source=$service){
    $a=$source.IndexOf($start)
    if($a -lt 0){throw $start}
    $b=$source.IndexOf($stop,$a+1)
    if($b -lt 0){throw $stop}
    $source.Substring($a,$b-$a).Replace('@Override ','').Replace('android.os.Binder','Binder')
}
$start=Read-DeltaMethod 'private void startGame(' 'private volatile Object generation'
$stop=Read-DeltaMethod 'public synchronized String closeScreenAndStopGame(' '@Override public synchronized String wakeForPatrol'
$body=(Get-Content "$PSScriptRoot/ActivityChecks.java.in" -Raw).Replace('// SERVICE_START',$start).Replace('// SERVICE_STOP',$stop)
$main=Get-Content "$PSScriptRoot/../src/local/delta/collector/Main.java" -Raw
$body=$body.Replace('// CLIENT_TICKET',(Read-DeltaMethod 'private static final class GameLaunch' 'final Handler timer=' $main))
$body=$body.Replace('// CLIENT_OPEN',(Read-DeltaMethod 'private void openNative(' 'private VirtualStart startup' $main))
$body=$body.Replace('// CLIENT_DELAY',(Read-DeltaMethod 'private void closeGameAfterRound(' 'void closeGameNow(' $main))
[IO.File]::WriteAllText("$Work/ActivityChecks.java",$body)
foreach($name in 'ActivityUtils','ActivityManagerBridge'){
    $content=(Get-Content "$base/$name.java" -Raw) -replace '(?m)^import android\..*$',''
    $content=$content.Replace('Class.forName("android.app.',('Class.forName("'+$ns+'.'))
    [IO.File]::WriteAllText("$Work/$name.java",$content)
}
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $Work "$Work/ActivityChecks.java" "$Work/ActivityUtils.java" "$Work/ActivityManagerBridge.java"
if($LASTEXITCODE){throw 'Activity replay compilation failed'}
& "$Jdk/bin/java.exe" -cp $Work "$ns.ActivityChecks"
if($LASTEXITCODE){throw 'Activity replay failed'}
