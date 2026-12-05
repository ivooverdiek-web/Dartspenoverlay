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

    // The orange stadium is itself saturated in the old colour mask.
    // These distinct flight colours exclude its plain orange surface.
    private static boolean flightColours(int[] pixels,int w,int h) {
        int n=0,green=0,yellow=0,red=0,purple=0,orange=0;
        for(int y=Math.round(.655f*h);y<Math.round(.80f*h);y++) {
            for(int x=Math.round(.34f*w);x<Math.round(.66f*w);x++) {
                int p=pixels[y*w+x],r=(p>>16)&255,g=(p>>8)&255,b=p&255;
                n++;
                if(g>125 && g-r>35 && g-b>35) green++;
                if(r>220 && g>175 && b<140 && g-b>70) yellow++;
                if(r>220 && g<120 && r-b>120) red++;
                if(b>65 && b-g>25 && r>40 && r-g>10) purple++;
                if(r>135 && g>45 && g<170 && r-g>35 && g-b>25 && r<225) orange++;
            }
        }
        if(n==0) return false;
        // Green/purple flight, dark multicolour flight, or fiery flight.
        boolean match=(green>.012f*n && yellow>.016f*n) ||
                (yellow>.025f*n && red>.035f*n) ||
                (purple>.025f*n && green>.012f*n);
        return match;
    }

    private static boolean orangeBackground(int[] pixels,int w,int h) {
        int count=0,n=0;
        for(int y=Math.round(.67f*h);y<Math.round(.82f*h);y+=3)
            for(int x=Math.round(.38f*w);x<Math.round(.62f*w);x+=3) {
                int p=pixels[y*w+x],r=(p>>16)&255,g=(p>>8)&255,b=p&255;
                n++;
                if(r>135 && g>45 && g<170 && r-g>35 && g-b>25 && r<225) count++;
            }
        return count>.15f*n;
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
        boolean distinct=flightColours(pixels,w,h);
        if(orangeBackground(pixels,w,h)) return distinct;
        return distinct || strong || animated;
    }
}
