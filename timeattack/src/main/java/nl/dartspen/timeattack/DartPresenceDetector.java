package nl.dartspen.timeattack;

/** Detect a centred resting dart by local outline contrast, rather than a
 * palette specific to a stadium or flight. Coordinates are normalized to the
 * portrait capture, and the wings must stand out from adjacent background. */
final class DartPresenceDetector {
    private DartPresenceDetector() {}
    private static final int GRID_W=114, GRID_H=256;

    private static int contrast(int a,int b) {
        return Math.max(Math.abs((a>>16&255)-(b>>16&255)),
                Math.max(Math.abs((a>>8&255)-(b>>8&255)),Math.abs((a&255)-(b&255))));
    }

    private static int sample(int[] pixels,int w,int h,int x,int y) {
        int px=Math.min(w-1,((2*x+1)*w)/(2*GRID_W));
        int py=Math.min(h-1,((2*y+1)*h)/(2*GRID_H));
        return pixels[py*w+px];
    }

    private static float edges(int[] pixels,int w,int h,int x0,int y0,int x1,int y1) {
        int sum=0,n=0;
        for(int y=y0;y<y1;y++) for(int x=x0;x<x1;x++) {
            int dx=contrast(sample(pixels,w,h,x-1,y),sample(pixels,w,h,x+1,y));
            int dy=contrast(sample(pixels,w,h,x,y-1),sample(pixels,w,h,x,y+1));
            sum+=Math.max(dx,dy);n++;
        }
        return sum/(float)n;
    }

    static final int NONE=0, POSSIBLE=1, STRONG=2;

    static boolean visible(int[] pixels,int w,int h) {
        return classify(pixels,w,h)==STRONG;
    }

    static int classify(int[] pixels,int w,int h) {
        if(pixels==null || w<220 || h<w || pixels.length<(long)w*h) return NONE;
        float left=edges(pixels,w,h,40,174,54,209);
        float right=edges(pixels,w,h,60,174,74,209);
        float shaft=edges(pixels,w,h,54,153,60,177);
        float flank=(edges(pixels,w,h,26,174,38,209)+
                edges(pixels,w,h,76,174,88,209))*.5f;
        if(Math.min(left,right)<30f || shaft<43f) return NONE;
        // Both wings must extend into the lower flight region, with a
        // central body. Reject outlines already moving up toward the board.
        float lowerLeft=edges(pixels,w,h,40,191,54,209);
        float lowerRight=edges(pixels,w,h,60,191,74,209);
        float body=edges(pixels,w,h,54,178,60,200);
        // Preserve the original silhouette rule for ordinary backgrounds.
        boolean silhouette = Math.min(left,right)>=40f &&
                Math.min(left,right)-flank>=10f &&
                Math.min(lowerLeft,lowerRight)>=35f && body>=35f;
        // A shrinking or rotating textured surround can raise flank
        // contrast even while the rocket-like flight is plainly visible.
        // Require much stronger independent shaft/body/wing evidence
        // before allowing that background-relative criterion to be relaxed.
        boolean strongInternalOutline = Math.min(left,right)>=52f &&
                shaft>=82f && Math.min(lowerLeft,lowerRight)>=36f &&
                body>=62f;
        // A rotating asymmetric flight can have a prominent lower edge
        // on only one side. Keep strong shaft and body requirements;
        // never infer readiness solely from a quiet or textured background.
        boolean asymmetricOutline = Math.min(left,right)>=55f &&
                shaft>=95f && body>=74f &&
                Math.max(lowerLeft,lowerRight)>=35f &&
                Math.min(lowerLeft,lowerRight)>=16f;
        if(silhouette || strongInternalOutline || asymmetricOutline) return STRONG;
        // A single weak silhouette is not readiness. The caller must see
        // repeated positive observations across distinct fresh live frames.
        boolean possible = shaft>=70f && body>=55f &&
                Math.max(lowerLeft,lowerRight)>=30f &&
                Math.max(left,right)>=42f &&
                (left+right)*.5f-flank>=8f;
        return possible ? POSSIBLE : NONE;
    }
}
