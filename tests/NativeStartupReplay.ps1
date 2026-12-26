param([Parameter(Mandatory)][string]$jdk,[Parameter(Mandatory)][string]$w)
# Supply an empty scratch directory. Substitute only Android APIs, the command runner and clock.
$s=Join-Path $PSScriptRoot '../src/local/delta/collector'
if(!(Test-Path -LiteralPath $w -PathType Container) -or (Get-ChildItem -LiteralPath $w -Force)){throw 'Use an empty test directory'}
$ErrorActionPreference='Stop'
$src=(Get-Content "$s/NativeScreen.java" -Raw) -replace '(?m)^import android\..*$', '' -replace 'android.util.Log.i','Log.i' -replace 'Thread.sleep\(','SystemClock.sleep('
$service=Get-Content "$s/ScreenService.java" -Raw
function Extract-Method([string]$start,[string]$stop){
    $a=$service.IndexOf($start)
    $b=$service.IndexOf($stop,$a+1)
    if($a -lt 0 -or $b -le $a){throw $start}
    $service.Substring($a,$b-$a).Replace('@Override ','')
}
$gesture=Extract-Method 'public synchronized String gesture(' '@Override public String gameProbe'
# Scoped launch and stop are replayed in ActivityReplay.ps1.
$m=@'
class SystemClock {
 static long t=1;
 static long elapsedRealtime(){return t;}
 static void sleep(long n){t+=n;}
}
class Bitmap {
 int w,h,color;
 Bitmap(int w,int h,int color){this.w=w;this.h=h;this.color=color;}
 int getWidth(){return w;}
 int getHeight(){return h;}
 int getPixel(int a,int b){return color==42?(Math.abs(a-259)<72 && Math.abs(b-590)<32?0xffffff:0):color;}
 void recycle(){}
 static Bitmap createScaledBitmap(Bitmap b,int x,int y,boolean f){return new Bitmap(x,y,b.color);}
}
class NativeCapture {
 static int frames,portrait,color,delay,fail;
 static boolean png;
 void cancel(){}
 Bitmap take(int w,int h)throws IOException{
  if(fail>0){fail--;throw new IOException("busy");}
  frames++;SystemClock.t+=delay;
  if(png){png=false;return null;}
  if(portrait-->0)return new Bitmap(1080,2400,color);
  return new Bitmap(color==43?2304:2400,1080,color);
 }
}
class Display {
 Display getDisplay(){return this;}
 int getDisplayId(){return 51;}
}
// Intercept the transport only. Preserve the real frame and dispatch decisions in both modes.
class MaaInput {
 String send(int display,int x,int y,int a,int b,int ms,java.util.function.BooleanSupplier current){
  if(!current.getAsBoolean())throw new AssertionError("input after cancellation");
  return ScreenService.command("/system/bin/input","-d",""+display,ms==0?"tap":"swipe",""+x,""+y,""+a,""+b);
 }
}
class ScreenService {
 final MaaInput input=new MaaInput();
 Object activeComponent=new Object();
 Display display=new Display();
 Object generation=new Object();
 static int taps;
 static String last="";
 static String command(String... a){
  last=String.join(" ",a);
  if(a[0].endsWith("input"))taps++;
  else throw new AssertionError("unexpected query "+last);
  return "";
 }
 void checkLaunch(Object token){if(token!=generation)throw new AssertionError();}
 int virtualStartupFocus(){throw new AssertionError("focus gate");}
METHODS
}
class Log { static void i(String tag,String text){} }
class Probe {
 static int checks;
 static void check(boolean ok){if(!ok)throw new AssertionError("case "+checks+" last="+ScreenService.last);checks++;}
 public static void main(String[] args){
  NativeScreen n=new NativeScreen(new MaaInput());
  long[] info=new long[2];
  NativeCapture.portrait=4;
  check(n.frame(info)!=null && SystemClock.t==721);
  check(n.gesture(info[0],100,100,100,100,0).isEmpty() && ScreenService.taps==1);
  NativeCapture.portrait=3;
  check(n.frame(info)!=null && SystemClock.t==1261);
  NativeCapture.color=0xffffff;
  check(n.gesture(info[0],100,100,100,100,0).contains("reason=global") && ScreenService.taps==1);
  check(n.frame(info)!=null);
  check(n.gesture(info[0],100,100,100,300,150).isEmpty() && ScreenService.taps==2);
  NativeCapture.png=true;
  int before=NativeCapture.frames;
  check(n.frame(info)!=null && NativeCapture.frames==before+2);
  SystemClock.t+=4500;
  check(n.gesture(info[0],100,100,100,100,0).contains("reason=expired_before_capture ageMs=4500") && ScreenService.taps==2);
  check(n.frame(info)!=null);
  before++;
  n.cancel();
  check(n.frame(info)==null && NativeCapture.frames==before+2);
  NativeCapture.portrait=100;
  long since=SystemClock.t;
  check(new NativeScreen(new MaaInput()).frame(info)==null && SystemClock.t-since>=10000 && SystemClock.t-since<10200);
  ScreenService remote=new ScreenService();
  check(remote.gesture(1,2,1,2,0).isEmpty() && ScreenService.last.contains("-d 51 tap 1 2"));
  check(remote.gesture(1,2,2,3,200).isEmpty() && ScreenService.taps==4);
  n=new NativeScreen(new MaaInput());
  check(n.frame(info)!=null);
  SystemClock.t+=4499;
  check(n.gesture(info[0],100,100,100,100,0).isEmpty() && ScreenService.taps==5);
  check(n.frame(info)!=null);
  SystemClock.t+=4400;
  NativeCapture.delay=100;
  check(n.gesture(info[0],100,100,100,100,0).contains("reason=expired_after_capture ageMs=4500") && ScreenService.taps==5);
  NativeCapture.delay=0;
  for(int k=0;k<7;k++){
   NativeCapture.color=0;
   check(n.frame(info)!=null);
   NativeCapture.color=k==4?43:k==5?0xffffff:42;
   if(k==6)SystemClock.t+=4500;
   int sent=ScreenService.taps;
   String r=n.gesture(info[0],259,590,k==2?310:259,k==1?590:330,k==1?0:750,k!=0);
   // A lit or animated button alone does not cancel the tap.
   if(k<4)check(r.isEmpty() && ScreenService.taps==sent+1);
   else check(r.contains("reason="+(k==4?"size":k==5?"global":"expired_before_capture")) && ScreenService.taps==sent);
  }
  NativeCapture.color=0;
  check(n.frame(info)!=null);
  long began=SystemClock.t;
  int count=ScreenService.taps;
  check(n.doubleTap(info[0],950,664).isEmpty() && ScreenService.taps==count+2);
  check(SystemClock.t-began==90);
  check(n.frame(info)!=null);
  NativeCapture.color=0xffffff;
  check(n.doubleTap(info[0],950,664).contains("reason=") && ScreenService.taps==count+2);
  // One missed capture on a loaded phone is retried, three in a row are not.
  NativeCapture.color=0;NativeCapture.fail=2;
  check(n.frame(info)!=null);
  NativeCapture.fail=3;
  check(n.frame(info)==null && info[0]==-7);
  System.out.println("PASS "+checks+" native, virtual, cancel, frame change and stop checks (commands intercepted)");
 }
}
'@
$waits=(Get-Content "$s/Waits.java" -Raw) -replace '(?m)^package .*$',''
$body=($src+[char]10+$waits+[char]10+$m.Replace('METHODS',$gesture)).Replace('import java.io.*;','import java.io.*; import java.util.Arrays;')
[IO.File]::WriteAllText("$w/Probe.java",$body)
& "$jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $w "$w/Probe.java"
if($LASTEXITCODE){throw "mock compilation failed"}
& "$jdk/bin/java.exe" -cp $w local.delta.collector.Probe
if($LASTEXITCODE){throw "mock test failed"}
