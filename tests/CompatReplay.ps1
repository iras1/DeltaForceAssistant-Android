#requires -Version 7.2
param([Parameter(Mandatory)][string]$Jdk,[Parameter(Mandatory)][string]$Work)
$ErrorActionPreference='Stop'
$src=Join-Path $PSScriptRoot '../src/local/delta/collector'
$maa=Join-Path $PSScriptRoot '../maa/com/aliothmoon/maafw'
$null=New-Item -ItemType Directory -Force -Path $Work
function Get-ControlExcerpt([string]$path,[string]$first,[string]$last){
    $source=Get-Content -LiteralPath $path -Raw
    $a=$source.IndexOf($first,[StringComparison]::Ordinal)
    if($a -lt 0){throw $first}
    $b=$source.IndexOf($last,$a,[StringComparison]::Ordinal)
    if($b -le $a){throw $last}
    $source.Substring($a,$b-$a)
}
$owner=Get-ControlExcerpt "$maa/privileged/WorkerConnector.java" '    private final class Owner extends Binder' '    @Override public void connect('
$dispatch=Get-ControlExcerpt "$src/CompatService.java" '    @Override public boolean onTransact(' '    public static void main('
$provider=Get-ControlExcerpt "$maa/root/RootServiceBootstrapProvider.java" '    @Override public final Bundle call(' '    public Cursor query('
$client=Get-ControlExcerpt "$maa/root/RootServiceBootstrapClient.java" '    static RootServiceBootstrapClient attach(' '    private static Bundle lease('
$fixture=Get-Content -LiteralPath "$PSScriptRoot/privilege/CompatReplay.java.in" -Raw
$replay=$fixture.Replace('// INSERT_OWNER',$owner).Replace('// INSERT_DISPATCH',$dispatch).Replace('// INSERT_PROVIDER',$provider).Replace('// INSERT_CLIENT',$client)
[IO.File]::WriteAllText("$Work/CompatReplay.java",$replay)
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $Work "$Work/CompatReplay.java"
if($LASTEXITCODE){throw 'compile'}
& "$Jdk/bin/java.exe" -ea -cp $Work local.delta.collector.CompatReplay
if($LASTEXITCODE){throw 'replay'}
