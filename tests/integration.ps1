param([Parameter(Mandatory)][string]$Jdk)
$ErrorActionPreference='Stop'
$src=Join-Path $PSScriptRoot '../src/local/delta/collector'
$dest=Join-Path $env:TEMP ('df-integration-test-'+[guid]::NewGuid())
$null=New-Item -ItemType Directory $dest,"$dest/replay"
$files=foreach($f in 'StartupFocus','NativeLayers','Pinky','AppProfile','GameChoice','ChoiceGuard','PickerWindow','PickerEvidence','LaunchCheck','ServiceGuard','ScreenCompat','DisplayHint'){ "$src/$f.java" }
& "$PSScriptRoot/ActivityReplay.ps1" -Jdk $Jdk -Work (Join-Path $dest "activity")
& "$PSScriptRoot/TimeoutReplay.ps1" -Jdk $Jdk -Work (Join-Path $dest "retry")
$tests='StartupFocusTest','GameChoiceChecks','PinkyChecks','PickerEvidenceTest','AppProfileChecks','LaunchChecks','ChoiceGuardChecks','WindowChecks','PickerWindowChecks','DisplayHintChecks'
$files+=foreach($f in $tests){ "$PSScriptRoot/$f.java" }
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $dest $files
if($LASTEXITCODE){throw 'integration compile failed'}
foreach($f in $tests){
    & "$Jdk/bin/java.exe" -cp $dest "local.delta.collector.$f"
    if($LASTEXITCODE){throw "$f failed"}
}
& "$PSScriptRoot/NativeStartupReplay.ps1" -jdk $Jdk -w "$dest/replay"
& "$PSScriptRoot/PickerReplay.ps1" -Jdk $Jdk -Dest $dest
& "$PSScriptRoot/VisualPickerReplay.ps1" -Jdk $Jdk -Dest $dest
