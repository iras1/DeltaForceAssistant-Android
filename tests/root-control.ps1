#requires -Version 7
param([Parameter(Mandatory)][string]$Jdk,[Parameter(Mandatory)][string]$Output)
$ErrorActionPreference='Stop'
$null=New-Item -ItemType Directory -Path $Output -Force
$s=Join-Path $PSScriptRoot '../src/local/delta/collector'
$main=Get-Content "$s/Main.java" -Raw
function Get-ControllerBlock([string]$Start,[string]$End) {
    $a=$main.IndexOf($Start,[StringComparison]::Ordinal)
    $b=$main.IndexOf($End,$a,[StringComparison]::Ordinal)
    if($a -lt 0 -or $b -le $a){throw "Controller fixture mismatch $Start"}
    return $main.Substring($a,$b-$a)
}
$startBlock=Get-ControllerBlock 'void closeShell(Shell' 'void bindRoot(Shell'
$failureBlock=Get-ControllerBlock 'private void bindingFailed(ScreenConnection' 'void closeScreenService()'
$template=Get-Content "$PSScriptRoot/RootLifecycle.java.in" -Raw
$template.Replace('// INSERT_FAILURE',$failureBlock).Replace('// INSERT_START',$startBlock) | Set-Content "$Output/Main.java"
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $Output "$Output/Main.java" "$s/RootBootstrap.java" "$s/ServerLease.java" "$PSScriptRoot/ServerLeaseTest.java" "$s/ScreenCompat.java" "$PSScriptRoot/ScreenCompatChecks.java"
if($LASTEXITCODE){throw 'controller test compilation failed'}
foreach($name in 'Main','ServerLeaseTest','ScreenCompatChecks'){
    & "$Jdk/bin/java.exe" -ea -cp $Output "local.delta.collector.$name"
    if($LASTEXITCODE){throw $name}
}
