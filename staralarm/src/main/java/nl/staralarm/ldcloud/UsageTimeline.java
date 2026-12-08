package nl.staralarm.ldcloud;

/** One chronological snapshot of the overlapping Android usage-event window.
 * Keep entry evidence independently of the final foreground app. */
final class UsageTimeline {
    final String target;
    String foreground, activity;
    long foregroundAt=-1L, targetEntryAt=-1L, departureAt=-1L;

    UsageTimeline(String target){this.target=target;}

    void accept(String pkg,String cls,long at,boolean resume){
        if(pkg==null || at<foregroundAt)return;
        if(resume){
            if(target.equals(pkg)){
                targetEntryAt=at;
                departureAt=-1L;
            }else if(targetEntryAt>=0 && departureAt<0){
                departureAt=at;
            }
            foreground=pkg;activity=cls;foregroundAt=at;
        }else if(pkg.equals(foreground) &&
                (activity==null || cls==null || activity.equals(cls))){
            if(target.equals(pkg) && targetEntryAt>=0 && departureAt<0)
                departureAt=at;
            foreground="";activity=null;foregroundAt=at;
        }
    }

    boolean newEntry(long handledAt){return targetEntryAt>handledAt;}
}
