package local.delta.collector;

import java.util.concurrent.ThreadLocalRandom;

/** Finalize after re-location. Choose a side here, then let Maa Uniform pick a pixel.
 *  A one-pixel-high strip prevents vertical drift. Exclude the original center on retries. */
final class RetryAim {
    private RetryAim(){}
    static final class Band {
        final int left,width;
        Band(int left,int width){this.left=left;this.width=width;}
    }
    static Band band(int center,int room,int width){
        int radius=Math.min(8,Math.min(room,Math.min(center,width-1-center)));
        if(radius<=0)return new Band(center,1);
        boolean right=ThreadLocalRandom.current().nextBoolean();
        return new Band(right?center+1:center-radius,radius);
    }
    static int button(String key,int sent){
        if(sent<=0)return 0;
        switch(key){
            case "Enter": case "Play": case "Confirm": case "FishPrompt": return 6;
            case "Upgrade": case "Lobby": case "Select": return 4;
            case "Reward": return 8;
            default:return 2; // Back arrow or a small close icon.
        }
    }
}
