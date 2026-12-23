#requires -Version 7.2
param(
    [Parameter(Mandatory)][string]$Jdk,
    [Parameter(Mandatory)][string]$Work,
    [ValidateSet('Shizuku','Root')][string]$Suite='Shizuku'
)
$ErrorActionPreference='Stop'
$null=New-Item -ItemType Directory -Force -Path $Work
$maa=Join-Path $PSScriptRoot '../maa/com/aliothmoon/maafw/privileged'
$main=Get-Content -LiteralPath "$PSScriptRoot/../src/local/delta/collector/Main.java" -Raw
function Get-ControlCode([string]$start,[string]$end){
    $a=$main.IndexOf($start,[StringComparison]::Ordinal)
    $b=$main.IndexOf($end,$a+1,[StringComparison]::Ordinal)
    if($a -lt 0 -or $b -le $a){throw $start}
    $main.Substring($a,$b-$a)
}
$body=Get-Content -LiteralPath "$maa/RemoteServiceHost.java" -Raw
$hostClass=$body.Substring($body.IndexOf('public abstract class RemoteServiceHost')).Replace('public abstract class','static abstract class')
$fixture=Get-Content -LiteralPath "$PSScriptRoot/RootLifecycle.java.in" -Raw
$java=$fixture.Replace('// INSERT_HOST',$hostClass).
    Replace('// INSERT_PERMISSION',(Get-ControlCode '    final Shizuku.OnRequestPermissionResultListener permission=' '    private static final MarketGate.Launch')).
    Replace('// INSERT_BEGIN',(Get-ControlCode '    private void startBinding(' '    private void saveControl(')).
    Replace('// INSERT_CALLBACKS',(Get-ControlCode '    private final class ScreenConnection' '    private void closeBoundGame(')).
    Replace('// INSERT_FAILURE',(Get-ControlCode '    private void bindingFailed(' '    void closeScreenService()'))
[IO.File]::WriteAllText("$Work/Main.java",$java)
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $Work "$Work/Main.java" "$maa/RootBootstrap.java" "$maa/RemoteServiceManager.java" "$PSScriptRoot/privilege/${Suite}Replay.java"
if($LASTEXITCODE){throw 'Binding fixture compilation failed'}
& "$Jdk/bin/java.exe" -ea -cp $Work "com.aliothmoon.maafw.privileged.${Suite}Replay"
if($LASTEXITCODE){throw 'Binding replay failed'}
