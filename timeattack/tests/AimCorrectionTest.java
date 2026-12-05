package nl.dartspen.timeattack;
public final class AimCorrectionTest {
    private static void check(boolean ok) {
        if(!ok) throw new AssertionError("Aim correction invariant failed");
    }
    private static void near(float a,float b) {check(Math.abs(a-b)<.0001f);}
    public static void main(String[] args) {
        near(AimCorrection.factor(.57f,0),1f);
        near(AimCorrection.factor(1f,300),1f);
        near(AimCorrection.factor(.57f,150),.871f);
        near(AimCorrection.factor(.57f,300),.742f);
        near(AimCorrection.factor(.57f,500),.742f);
        near(AimCorrection.factor(.1f,300),.65f);
        near(AimCorrection.factor(2f,300),1.05f);
        near(AimCorrection.factor(Float.NaN,300),1f);
        check(AimCorrection.duration(25,.742f)==25);
        check(AimCorrection.duration(100,.742f)==74);
        check(AimCorrection.sampleTime(25,25,25)==25);
        check(AimCorrection.sampleTime(50,100,74)==37);
        System.out.println("Aim correction tests passed");
    }
}
