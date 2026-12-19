param($jdk,$w,$frames)
$ErrorActionPreference="Stop"
$s="$PSScriptRoot/../src/local/delta/collector"
$hud=(Get-Content "$s/HudGeometry.java" -Raw) -replace '(?m)^import android\..*$',''
[IO.File]::WriteAllText("$w/HudGeometry.java",$hud)
$native=Get-Content "$s/NativeScreen.java" -Raw
$sample=$native.Substring($native.IndexOf("private int[] sample"),$native.IndexOf("private static final long INPUT_LIMIT")-$native.IndexOf("private int[] sample"))
$diff=$native.Substring($native.IndexOf("private String difference"),$native.IndexOf("private int width,height")-$native.IndexOf("private String difference"))
$code=@"
package local.delta.collector;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.File;
class Bitmap {
 BufferedImage im;
 Bitmap(String path)throws Exception{
  BufferedImage r=ImageIO.read(new File(path));
  if(r.getHeight()!=1440||r.getWidth()!=3200)throw new IllegalArgumentException(path);
  im=new BufferedImage(1600,720,BufferedImage.TYPE_INT_RGB);
  for(int y=0;y<720;y++)for(int x=0;x<1600;x++){
   int a=r.getRGB(x*2,y*2),b=r.getRGB(x*2+1,y*2),c=r.getRGB(x*2,y*2+1),d=r.getRGB(x*2+1,y*2+1),v=0;
   for(int k=0;k<24;k+=8)v|=((((a>>k)&255)+((b>>k)&255)+((c>>k)&255)+((d>>k)&255)+2)/4)<<k;
   im.setRGB(x,y,v);
  }
 }
 boolean isRecycled(){return false;}
 int getWidth(){return 1600;} int getHeight(){return 720;}
 void getPixels(int[] p,int o,int s,int x,int y,int w,int h){im.getRGB(x,y,w,h,p,o,s);}
 int getPixel(int x,int y){return im.getRGB(x,y);}
}
class Measure {
 int canvas=1600;
 $sample
 $diff
 public static void main(String[] args)throws Exception{
  Bitmap a=null;int last=0;
  for(int n=5;n<=44;n++){
   Bitmap b=new Bitmap(args[0]+"/run"+n+".png");
   int inset=HudGeometry.back(b);
   if(a!=null&&n!=35&&last>=0){
    int global=0,local=0,total=0;
    for(int y=0;y<720;y+=8)for(int x=0;x<1600;x+=8){
     int p=a.getPixel(x,y),q=b.getPixel(x,y),sum=0;
     for(int k=0;k<24;k+=8)sum+=Math.abs(((p>>k)&255)-((q>>k)&255));
     if(sum>120)global++;
     if(Math.abs(x-190-last)<72&&Math.abs(y-590)<32){total++;if(sum>120)local++;}
    }
    Measure m=new Measure();
    int[] prior=m.sample(a),fresh=m.sample(b);
    String strict=m.difference(prior,fresh,190+last,590,false);
    String scroll=m.difference(prior,fresh,190+last,590,true);
    if((strict!=null)!=(local*4>=total||global>=4500)||(scroll!=null)!=(global>=4500))throw new AssertionError(n);
    if(n==38 && (strict==null || scroll!=null))throw new AssertionError("missing local-only case");
    System.out.printf("%d-%d inset=%d x=%d global=%d/18000 local=%d/%d strictReject=%b scrollReject=%b%n",n-1,n,last,190+last,global,local,total,strict!=null,scroll!=null);
   }
   a=b;last=inset;
  }
 }
}
"@
[IO.File]::WriteAllText("$w/Measure.java",$code)
& "$jdk/bin/javac.exe" -encoding UTF-8 -d $w "$w/HudGeometry.java" "$w/Measure.java"
if($LASTEXITCODE){throw 'compile'}
& "$jdk/bin/java.exe" -cp $w local.delta.collector.Measure $frames
if($LASTEXITCODE){throw 'replay'}
