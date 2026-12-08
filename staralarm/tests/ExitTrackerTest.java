package nl.staralarm.ldcloud;
public final class ExitTrackerTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        ExitTracker t=new ExitTracker();
        check(t.observe(false,0,false)==0);
        check(t.observe(true,100,false)==1);
        check(t.observe(false,200,false)==0);
        check(t.observe(true,300,false)==0);
        check(t.observe(false,400,false)==0);
        check(t.observe(false,1400,false)==2);
        check(t.observe(false,2400,false)==0);
        check(t.observe(true,3000,false)==1);
        check(t.observe(false,3100,true)==2);
        check(t.observe(false,3200,true)==0);
        // Returning immediately after a scheduled exit is a new entry;
        // the next exit is independent and can schedule another full timer.
        check(t.observe(true,3300,false)==1);
        check(t.observe(false,3400,false)==0);
        check(t.observe(false,4400,false)==2);
        check(t.observe(true,4500,false)==1);
        check(t.observe(true,4600,false)==0);
        check(t.observe(false,4700,false)==0);
        check(t.observe(false,5700,false)==2);
        check(t.lastExitAt()==4700);
        check(t.observe(true,5800,false)==1);
        check(t.observe(false,5900,false)==0);
        check(t.observe(false,6900,false)==2);
        check(t.lastExitAt()==5900);
        System.out.println("Exit transition tests passed");
    }
}
