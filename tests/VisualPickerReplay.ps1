# Optional desktop inference uses com.microsoft.onnxruntime:onnxruntime:1.20.0.
param([Parameter(Mandatory)][string]$Jdk,[Parameter(Mandatory)][string]$Dest,[string]$OrtJar)
$ErrorActionPreference='Stop'
$src=Join-Path $PSScriptRoot '../src/local/delta/collector'
$dir=Join-Path $Dest 'visual-checks'
[void][IO.Directory]::CreateDirectory($dir)
$cp="$dir;$Dest"
$extra=@()
if($OrtJar){
    if((Get-FileHash -LiteralPath $OrtJar).Hash -ne 'C46608681692B3693914DEFB42FA3119AD7CB6146870581ECE247E0ED5793FE8'){throw 'Unexpected desktop OCR library'}
    $cp+=";$OrtJar"
    $extra+= 'ocr'
    $reader=(Get-Content "$src/LineReader.java" -Raw) -replace '(?m)^import android\..*$',''
}else{
    $reader='package local.delta.collector; class LineReader implements AutoCloseable {LineReader(Context c){} String read(Bitmap b,int x,int y,int w,int h){throw new AssertionError();} public void close(){}}'
}
$code=(Get-Content "$src/VisualPicker.java" -Raw).Replace('import android.graphics.Bitmap;','')
[IO.File]::WriteAllText("$dir/VisualPicker.java",$code)
[IO.File]::WriteAllText("$dir/LineReader.java",$reader)
Copy-Item -LiteralPath "$PSScriptRoot/VisualPickerChecks.java.in" -Destination "$dir/VisualPickerChecks.java"
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -cp $cp -d $dir "$dir/LineReader.java" "$dir/VisualPicker.java" "$dir/VisualPickerChecks.java" "$src/AppProfile.java" "$src/GameChoice.java" "$src/ChoiceGuard.java" "$src/Pinky.java"
if($LASTEXITCODE){throw 'visual picker compile'}
& "$Jdk/bin/java.exe" "-Dfile.encoding=UTF-8" "-Dsun.stdout.encoding=UTF-8" "-Djava.awt.headless=true" "-Djava.io.tmpdir=$dir" "-Dassets=$PSScriptRoot/../assets" -cp $cp local.delta.collector.VisualPickerChecks @extra
if($LASTEXITCODE){throw 'visual picker replay'}
