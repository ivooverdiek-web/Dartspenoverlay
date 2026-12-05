package nl.dartspen.timeattack;

/** Experimental local readiness classifier for the three colourful dart
 * designs in the supplied portrait training footage. No image is stored. */
final class DartPresenceDetector {
    private DartPresenceDetector() {}

    private static boolean vivid(int p) {
        int r=(p>>16)&255, g=(p>>8)&255, b=p&255;
        return (r>175 && g>75 && r-b>75 && g-b>35) ||
                (g>165 && g-r>45 && g-b>55);
    }

    private static float fraction(int[] pixels,int w,int h,
                                  float x0,float y0,float x1,float y1) {
        int a=Math.max(0,Math.round(x0*w)), c=Math.min(w,Math.round(x1*w));
        int b=Math.max(0,Math.round(y0*h)), d=Math.min(h,Math.round(y1*h));
        int n=0, hit=0;
        for(int y=b;y<d;y++) for(int x=a;x<c;x++) {
            n++;
            if(vivid(pixels[y*w+x])) hit++;
        }
        return n==0 ? 0f : hit/(float)n;
    }

    static boolean visible(int[] pixels,int w,int h) {
        if(pixels==null || w<220 || h<w || pixels.length<(long)w*h)
            return false;
        // A ready dart has a shaft near the middle and two bright wings
        // lower down. Requiring central AND side features rejects the gold
        // stadium border and most upward flight trails.
        float shaft=fraction(pixels,w,h,.465f,.547f,.535f,.648f);
        float centre=fraction(pixels,w,h,.465f,.641f,.535f,.805f);
        float left=fraction(pixels,w,h,.325f,.641f,.465f,.805f);
        float right=fraction(pixels,w,h,.535f,.641f,.675f,.805f);
        float bottom=fraction(pixels,w,h,.465f,.703f,.535f,.774f);
        // Preserve the original strong match. The alternative covers
        // darker phases of animated dart flights, where the bottom-centre
        // brightness changes substantially despite the dart still being
        // at its resting position. Both side wings and the shaft remain
        // required; this is not a timer-based fallback.
        boolean strong = shaft>.12f && centre>.17f && left>.075f &&
                right>.075f && bottom>.12f;
        boolean animated = shaft>.14f && centre>.12f &&
                Math.min(left,right)>.03f && left+right>.085f;
        return strong || animated;
    }
}
