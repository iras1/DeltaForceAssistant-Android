param([Parameter(Mandatory)][string]$Jdk,[Parameter(Mandatory)][string]$Platform)
$ErrorActionPreference='Stop'
$src=Join-Path $PSScriptRoot '../src/local/delta/collector'
$maa=Join-Path $PSScriptRoot '../maa/com/aliothmoon/maafw/remote/internal'
$dest=Join-Path $env:TEMP ('df-permission-test-'+[guid]::NewGuid())
$null=New-Item -ItemType Directory $dest
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -cp "$Platform/android.jar" -d $dest "$maa/PermissionGrantHelper.java" "$maa/AppOpsHelper.java" "$src/HelperSetup.java" "$src/FlowRecovery.java" "$PSScriptRoot/RecoveryChecks.java" "$src/PermissionOptions.java" "$src/AutoStartTargets.java" "$PSScriptRoot/PermissionOptionsChecks.java" "$PSScriptRoot/PermissionChecks.java"
if($LASTEXITCODE){throw 'Permission checks failed to compile'}
foreach($test in 'PermissionOptionsChecks','PermissionChecks','RecoveryChecks'){
    & "$Jdk/bin/java.exe" -cp "$dest;$Platform/android.jar" "local.delta.collector.$test"
    if($LASTEXITCODE){throw "$test failed"}
}
