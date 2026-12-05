package nl.dartspen.timeattack;
public final class ReadinessEvidenceTest {
    private static void check(boolean ok) {
        if(!ok) throw new AssertionError("Readiness evidence invariant failed");
    }
    public static void main(String[] args) {
        ReadinessEvidence e=new ReadinessEvidence();
        int n=DartPresenceDetector.NONE,p=DartPresenceDetector.POSSIBLE,s=DartPresenceDetector.STRONG;
        check(!e.observe(p,100,true));
        check(!e.observe(p,180,true));
        check(e.observe(p,260,true));
        check(!e.observe(n,300,true));
        check(!e.observe(p,400,true));
        check(!e.observe(p,480,true));
        check(!e.observe(p,800,true)); // gap resets evidence
        check(!e.observe(p,880,true));
        check(!e.observe(p,880,true)); // duplicate frame
        check(e.observe(p,960,true));
        e.reset();
        check(!e.observe(p,1000,true)); // reset on dispatch
        check(!e.observe(p,1080,true));
        check(!e.observe(p,1160,false)); // no weak screenshot fallback
        check(e.observe(s,1200,false));
        check(!e.observe(n,1300,true));
        check(e.observe(s,1400,true));
        check(DartPresenceDetector.classify(null,570,1280)==n);
        System.out.println("Readiness evidence tests passed");
    }
}
