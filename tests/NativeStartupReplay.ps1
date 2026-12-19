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
$close=Extract-Method 'public synchronized String closeScreenAndStopGame(' '@Override public synchronized String wakeForPatrol'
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
 static int frames,portrait,color,delay;
 static boolean png;
 void cancel(){}
 Bitmap take(int w,int h){
  frames++;SystemClock.t+=delay;
  if(png){png=false;return null;}
  if(portrait-->0)return new Bitmap(1080,2400,color);
  return new Bitmap(color==43?2304:2400,1080,color);
 }
}
class ComponentName {
 static ComponentName unflattenFromString(String s){return ScreenService.game;}
 String getPackageName(){return GuidePolicy.GAME;}
}
class GuidePolicy {static final String GAME="test.game";}
class Pinky {static String user(String v){return v.contains("@")?"999":"";}}
class Display {
 Display getDisplay(){return this;}
 int getDisplayId(){return 51;}
}
class ScreenService {
 static final ComponentName game=new ComponentName();
 ComponentName activeComponent=game;
 Display display=new Display();
 Object generation=new Object();
 String activeEntry="test.game/.Game",activeUser="";
 static int taps,stops;
 static String last="";
 static String command(String... a){
  last=String.join(" ",a);
  if(a[0].endsWith("input"))taps++;
  else if(a[1].equals("force-stop"))stops++;
  else if(a[1].equals("package"))return "test.game/.Game";
  else throw new AssertionError("unexpected query "+last);
  return "";
 }
 void checkLaunch(Object token){if(token!=generation)throw new AssertionError();}
 ComponentName parseComponent(String v){return game;}
 String targetUser(String v){return Pinky.user(v);}
 void closeScreen(){activeComponent=null;}
 int virtualStartupFocus(){throw new AssertionError("focus gate");}
METHODS
}
class Probe {
 static int checks;
 static void check(boolean ok){if(!ok)throw new AssertionError("case "+checks+" last="+ScreenService.last);checks++;}
 public static void main(String[] args){
  NativeScreen n=new NativeScreen();
  long[] info=new long[2];
  NativeCapture.portrait=4;
  check(n.frame(info)!=null && SystemClock.t==721);
  check(n.gesture(info[0],100,100,100,100,0).isEmpty() && ScreenService.taps==1);
  NativeCapture.portrait=3;
  check(n.frame(info)!=null && SystemClock.t==1261);
  NativeCapture.color=0xffffff;
  check(n.gesture(info[0],100,100,100,100,0).contains("reason=global_local") && ScreenService.taps==1);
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
  check(new NativeScreen().frame(info)==null && SystemClock.t-since>=10000 && SystemClock.t-since<10200);
  ScreenService remote=new ScreenService();
  check(remote.gesture(1,2,1,2,0).isEmpty() && ScreenService.last.contains("-d 51 tap 1 2"));
  check(remote.gesture(1,2,2,3,200).isEmpty() && ScreenService.taps==4);
  check(remote.closeScreenAndStopGame(remote.activeEntry).isEmpty() && ScreenService.last.equals("/system/bin/am force-stop test.game"));
  check(remote.closeScreenAndStopGame(remote.activeEntry).isEmpty() && ScreenService.last.equals("/system/bin/am force-stop test.game"));
  remote.activeComponent=ScreenService.game;remote.activeUser="999";
  check(remote.closeScreenAndStopGame(remote.activeEntry).isEmpty() && ScreenService.last.equals("/system/bin/am force-stop --user 999 test.game"));
  check(ScreenService.stops==3);
  n=new NativeScreen();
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
   if(k==3)check(r.isEmpty() && ScreenService.taps==sent+1);
   else check(r.contains("reason="+(k==4?"size":k==5?"global_local":k==6?"expired_before_capture":"local")) && ScreenService.taps==sent);
  }
  System.out.println("PASS "+checks+" native, virtual, cancel, frame change and stop checks (commands intercepted)");
 }
}
'@
$body=($src+[char]10+$m.Replace('METHODS',($gesture+[char]10+$close))).Replace('import java.io.*;','import java.io.*; import java.util.Arrays;')
[IO.File]::WriteAllText("$w/Probe.java",$body)
& "$jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $w "$w/Probe.java"
if($LASTEXITCODE){throw "mock compilation failed"}
& "$jdk/bin/java.exe" -cp $w local.delta.collector.Probe
if($LASTEXITCODE){throw "mock test failed"}
