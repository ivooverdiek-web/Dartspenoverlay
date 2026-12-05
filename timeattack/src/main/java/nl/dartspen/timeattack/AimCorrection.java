package nl.dartspen.timeattack;

/** Bounded, direction-preserving stroke scaling for local practice.
 * Spatial scaling remains independent of the minimum gesture duration. */
final class AimCorrection {
    static final int MAX_STRENGTH=300;
    private AimCorrection() {}
    static float factor(float boardScale,int strengthPercent) {
        if(!Float.isFinite(boardScale) || boardScale<=0f) return 1f;
        float gain=Math.max(0,Math.min(MAX_STRENGTH,strengthPercent))/100f;
        return Math.max(.65f,Math.min(1.05f,1f+.20f*gain*(boardScale-1f)));
    }
    static long duration(long original,float factor) {
        return Math.max(25L,Math.min(30000L,Math.round(original*(double)factor)));
    }
    static long sampleTime(long time,long original,long duration) {
        return Math.max(0L,Math.min(duration,Math.round(time*(double)duration/Math.max(1L,original))));
    }
}
