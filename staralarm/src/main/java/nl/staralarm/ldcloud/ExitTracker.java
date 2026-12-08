package nl.staralarm.ldcloud;
/** Pure transition filter: entering cancels, leaving arms exactly once. */
final class ExitTracker {
    static final int NONE=0, ENTER=1, EXIT=2;
    private boolean inside;
    private long leftAt=-1, lastExitAt=-1;
    long lastExitAt(){return lastExitAt;}
    int observe(boolean target,long now,boolean screenOff) {
        if(target && !screenOff) {
            leftAt=-1;
            if(!inside) {inside=true;return ENTER;}
            return NONE;
        }
        if(!inside) return NONE;
        if(leftAt<0) leftAt=now;
        if(screenOff || now-leftAt>=1000) {
            inside=false;lastExitAt=leftAt;leftAt=-1;return EXIT;
        }
        return NONE;
    }
    boolean inside(){return inside;}
}
