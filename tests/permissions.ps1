param([Parameter(Mandatory)][string]$Jdk,[Parameter(Mandatory)][string]$Platform)
$ErrorActionPreference='Stop'
$src=Join-Path $PSScriptRoot '../src/local/delta/collector'
$dest=Join-Path $env:TEMP ('df-permission-test-'+[guid]::NewGuid())
$null=New-Item -ItemType Directory $dest
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -cp "$Platform/android.jar" -d $dest "$src/HelperSetup.java" "$src/PermissionOptions.java" "$src/AutoStartTargets.java" "$PSScriptRoot/PermissionOptionsChecks.java" "$PSScriptRoot/PermissionChecks.java"
if($LASTEXITCODE){throw 'Permission checks failed to compile'}
foreach($test in 'PermissionOptionsChecks','PermissionChecks'){
    & "$Jdk/bin/java.exe" -cp "$dest;$Platform/android.jar" "local.delta.collector.$test"
    if($LASTEXITCODE){throw "$test failed"}
}
