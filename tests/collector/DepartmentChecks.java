package local.delta.collector;

import android.graphics.Bitmap;
import java.util.Collections;

final class DepartmentChecks {
    static void run()throws Exception{
        int old=Bitmap.off;
        for(boolean nativeScreen:new boolean[]{true,false})
        for(boolean flow:new boolean[]{true,false})
        for(String test:new String[]{"ok","missing","stale","capture","cancel","noEntry","noReturn"}){
            Bitmap.off=nativeScreen?58:101;
            Main host=new Main(test,0){
                boolean nativeMode(){return nativeScreen;}
                Bitmap taskFrame(long[] stamp)throws Exception{
                    Bitmap b=super.taskFrame(stamp);
                    if(actions==1 && test.equals("capture"))throw new java.io.IOException();
                    if(actions==1 && test.equals("cancel"))throw new InterruptedException();
                    if(!b.page.equals("DEPT"))return b;
                    if(test.equals("stale"))stamp[0]=10000;
                    return new Bitmap("DEPT"){
                        public void getPixels(int[] a,int start,int stride,int x,int y,int w,int h){
                            if(w==HaffEvidence.W && h==HaffEvidence.H){
                                java.util.Arrays.fill(a,0);
                                HaffChecks.silver(a,435,32);
                            }else super.getPixels(a,start,stride,x,y,w,h);
                        }
                    };
                }
                void taskTap(int x,int y){
                    if(actions==0 && page.equals("HOME") && x==28+Bitmap.off && y==31)page="LOBBY";
                    else if(actions==1 && page.equals("LOBBY") && x==205+Bitmap.off && y==666)page="DEPT";
                    else if(actions==2 && page.equals("DEPT") && x==28+Bitmap.off && y==31)
                        page=test.equals("noReturn")?"UNKNOWN":"LOBBY";
                    else throw new AssertionError(test+" "+page+" "+x+","+y);
                    actions++;hiddenFrames=2;
                }
            };
            LineReader reader=new LineReader(){
                int wordCenter(String word){return word.equals("部门")?205+Bitmap.off:super.wordCenter(word);}
                String read(Bitmap b,int x,int y,int w,int h){
                    if(b.page.equals("LOBBY") && y==646 && w==120)return test.equals("noEntry")?"":"部门";
                    if(b.page.equals("DEPT") && y==13)return "部门";
                    if(b.page.equals("DEPT") && w==210)return test.equals("missing")?"":"45,819K115+";
                    return super.read(b,x,y,w,h);
                }
            };
            String key="haff.v1/game/Launcher/0/";
            host.fields.put(key,"1000/156M");
            String result;
            try{result=new CollectTask(host,reader,new TaskTrace()).run(!flow,flow);}
            catch(InterruptedException stop){if(test.equals("cancel"))continue;throw stop;}
            int taps=test.equals("capture")||test.equals("noEntry")?1:test.equals("stale")?2:3;
            boolean saved=test.equals("ok")||test.equals("noReturn");
            if(!java.util.Objects.equals(host.fields.get(key+"/previous"),saved?156000000L:null))
                throw new AssertionError("incorrect previous amount "+test);
            if(test.equals("cancel") || host.actions!=taps || host.paid+host.orders!=0
                    || !(flow?result.startsWith("流程测试成功"):result.split("\n").length==4)
                    || Collections.frequency(host.steps,"哈夫币识别失败")!=(test.equals("ok")?0:1)
                    || !host.fields.get(key).toString().endsWith(saved?"/45,819K":"1000/156M"))
                throw new AssertionError(test+" "+host.actions+" "+result+" "+host.steps);
        }
        Bitmap.off=old;
        System.out.println("PASS 28 department navigation, balance, failures and cancellation cases");
    }
}
