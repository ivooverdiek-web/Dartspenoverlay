package nl.staralarm.ldcloud;
public final class UsageTimelineTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        UsageTimeline t=new UsageTimeline("ld");
        t.accept("ld","game",100,true);
        t.accept("ld","game",150,false);
        t.accept("home","home",160,true);
        check(t.newEntry(0)); // quick open and minimize in one batch
        check(!"ld".equals(t.foreground));
        check(t.targetEntryAt==100 && t.departureAt==150);
        check(!t.newEntry(100)); // overlapping queries cannot restart old cycles
        t.accept("ld","game",200,true);
        t.accept("ld","other",201,true);
        t.accept("ld","game",202,false);
        check("ld".equals(t.foreground) && t.departureAt<0);
        t.accept("home","home",250,true);
        t.accept("other","other",300,true);
        check(t.departureAt==250); // switching other apps cannot extend timer
        t.accept("ld","game",400,true);
        check(t.newEntry(201) && t.departureAt<0);
        System.out.println("Usage timeline tests passed");
    }
}
