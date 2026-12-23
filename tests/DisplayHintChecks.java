package local.delta.collector;

/** Host checks for the home screen with and without an active virtual display. */
public final class DisplayHintChecks {
    private static int count;
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("display hint " + (count+1));
        count++;
    }

    private static double channel(int value) {
        double v = (value & 255)/255.0;
        return v <= .04045 ? v/12.92 : Math.pow((v+.055)/1.055,2.4);
    }

    private static double luminance(int rgb) {
        return .2126*channel(rgb >> 16) + .7152*channel(rgb >> 8) + .0722*channel(rgb);
    }

    public static void main(String[] args) {
        for (int sdk=30; sdk<=37; sdk++) {
            DisplayHint expected = sdk<33 ? DisplayHint.BASIC :
                    sdk==33 ? DisplayHint.SHARED : DisplayHint.INDEPENDENT;
            check(DisplayHint.resolve(sdk, "") == expected);
            check(DisplayHint.resolve(sdk,ScreenCompat.mode(sdk,0,0x380,1))==expected);
            DisplayHint reduced = sdk<33 ? DisplayHint.BASIC : DisplayHint.DOWNGRADED;
            check(DisplayHint.resolve(sdk,ScreenCompat.mode(sdk,1,0x380,1))==reduced);
            check(DisplayHint.resolve(sdk,ScreenCompat.mode(sdk,0,0,1))==reduced);
            check(DisplayHint.resolve(sdk,ScreenCompat.mode(sdk,0,0x380,0))==reduced);
            check(DisplayHint.resolve(sdk, "") == expected);
        }
        for (DisplayHint hint : DisplayHint.values()) {
            check(!hint.title.isEmpty() && hint.detail.contains("亮屏") && hint.detail.contains("解锁"));
            for (boolean dark : new boolean[]{false,true}) {
                double a=luminance(hint.ink(dark)), b=luminance(hint.background(dark));
                check((Math.max(a,b)+.05)/(Math.min(a,b)+.05) >= 4.5);
            }
        }
        System.out.println("Display hint checks passed: "+count);
    }
}
