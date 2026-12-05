package nl.dartspen.timeattack;

/** Temporal filter for uncertain shape observations. Uses capture times,
 * not processing times. No time-only positive classification. */
final class ReadinessEvidence {
    private long first=-1L,last=-1L;
    private int count;

    void reset() { first=last=-1L; count=0; }

    boolean observe(int level,long frameAt,boolean live) {
        if (!live || level!=DartPresenceDetector.POSSIBLE) {
            reset();
            return level==DartPresenceDetector.STRONG;
        }
        if(frameAt<=last) return false;
        if(first<0 || frameAt-last>250L) {
            first=frameAt;
            count=0;
        }
        last=frameAt;
        count++;
        return count>=3 && frameAt-first>=160L;
    }
}
