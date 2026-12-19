param([string]$Jdk,[string]$Dest)
$ErrorActionPreference='Stop'
$code=Get-Content -Raw "$PSScriptRoot/../src/local/delta/collector/SystemPicker.java"
$code=$code -replace '(?m)^import android\..*$','' -replace 'android.graphics.Bitmap','Bitmap' -replace 'android.util.Log','Log' -replace 'Thread.sleep','SystemClock.sleep'
$code=$code.Substring(0,$code.IndexOf('    private final HandlerThread')) + 'UiAutomation automation; private void connect(){automation=new UiAutomation();} public void close(){}' + $code.Substring($code.IndexOf('    static Matcher focus'))
$code | Set-Content -Encoding utf8 "$Dest/SystemPicker.java"
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -cp $Dest -d $Dest "$Dest/SystemPicker.java" "$PSScriptRoot/PickerReplay.java"
if($LASTEXITCODE){throw 'picker compile'}
& "$Jdk/bin/java.exe" -cp $Dest local.delta.collector.PickerReplay
if($LASTEXITCODE){throw 'picker replay'}
