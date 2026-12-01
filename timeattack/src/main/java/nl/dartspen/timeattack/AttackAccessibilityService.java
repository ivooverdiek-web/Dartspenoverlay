package nl.dartspen.timeattack;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.PointF;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * User-started local gesture replay. No screen reading, automatic matching,
 * button recognition, or injection of unrecorded actions.
 */
public final class AttackAccessibilityService extends AccessibilityService {
    interface Result { void onComplete(boolean success); }

    private static volatile AttackAccessibilityService instance;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static boolean isReady() { return instance != null; }

    static boolean replay(GestureStore.Gesture captured, Result listener) {
        AttackAccessibilityService service=instance;
        if(service==null || captured==null || captured.points.isEmpty()) {
            if(listener!=null)listener.onComplete(false);
            return false;
        }
        try {
            ArrayList<Segment> segments=makeSegments(captured);
            if(segments.isEmpty()) {
                if(listener!=null)listener.onComplete(false);
                return false;
            }
            return new Session(service,segments,listener).next();
        } catch(RuntimeException ex) {
            if(listener!=null)listener.onComplete(false);
            return false;
        }
    }

    private static final class Segment {
        final Path path;
        final long duration;
        Segment(Path path,long duration) {
            this.path=path;
            this.duration=duration;
        }
    }

    private static ArrayList<Segment> makeSegments(GestureStore.Gesture g) {
        ArrayList<Segment> output=new ArrayList<>();
        int count=g.points.size();
        float[] xs=new float[count],ys=new float[count];
        for(int i=0;i<count;i++) {
            PointF p=g.points.get(i);
            xs[i]=g.originX+p.x*g.width;
            ys[i]=g.originY+p.y*g.height;
        }
        long duration=Math.max(50L,Math.min(
                GestureDescription.getMaxGestureDuration(),g.durationMs));
        if(count==1) {
            Path tap=new Path();
            tap.moveTo(xs[0],ys[0]);
            output.add(new Segment(tap,duration));
            return output;
        }

        long sourceLast=g.timesMs.get(count-1);
        boolean timed=sourceLast>0 && g.timesMs.size()==count;
        long last=0;
        if(timed)for(Long t : g.timesMs) {
            if(t==null || t<last) {timed=false; break;}
            last=t;
        }
        int pieces=timed?(int)Math.max(1,Math.min(8,duration/100L)):1;
        if(pieces<=1) {
            Path path=new Path();
            path.moveTo(xs[0],ys[0]);
            for(int i=1;i<count;i++)path.lineTo(xs[i],ys[i]);
            output.add(new Segment(path,duration));
            return output;
        }
        for(int part=0;part<pieces;part++) {
            long startTime=duration*part/pieces;
            long endTime=duration*(part+1)/pieces;
            long begin=sourceLast*part/pieces;
            long finish=sourceLast*(part+1)/pieces;
            float[] start=locationAt(xs,ys,g.timesMs,begin);
            float[] end=locationAt(xs,ys,g.timesMs,finish);
            Path path=new Path();
            path.moveTo(start[0],start[1]);
            for(int i=1;i<count-1;i++) {
                long t=g.timesMs.get(i);
                if(t>begin && t<finish)path.lineTo(xs[i],ys[i]);
            }
            path.lineTo(end[0],end[1]);
            output.add(new Segment(path,Math.max(1L,endTime-startTime)));
        }
        return output;
    }

    private static float[] locationAt(float[] xs,float[] ys,List<Long> times,long time) {
        if(time<=0)return new float[]{xs[0],ys[0]};
        for(int i=1;i<times.size();i++) {
            if(time<=times.get(i)) {
                long start=times.get(i-1),end=times.get(i);
                float t=end<=start?1f:(float)(time-start)/(end-start);
                return new float[]{xs[i-1]+t*(xs[i]-xs[i-1]),
                        ys[i-1]+t*(ys[i]-ys[i-1])};
            }
        }
        int last=xs.length-1;
        return new float[]{xs[last],ys[last]};
    }

    private static final class Session {
        final AttackAccessibilityService service;
        final ArrayList<Segment> segments;
        final Result listener;
        final AtomicBoolean finished=new AtomicBoolean(false);
        GestureDescription.StrokeDescription previous;
        int index=0;

        Session(AttackAccessibilityService svc,ArrayList<Segment> strokes,Result r) {
            service=svc;
            segments=strokes;
            listener=r;
        }

        boolean next() {
            if(finished.get())return false;
            if(index>=segments.size()) {
                finish(true);
                return true;
            }
            Segment segment=segments.get(index);
            try {
                boolean continues=index<segments.size()-1;
                GestureDescription.StrokeDescription stroke=previous==null
                        ? new GestureDescription.StrokeDescription(
                                segment.path,0,segment.duration,continues)
                        : previous.continueStroke(segment.path,0,segment.duration,continues);
                GestureDescription description=new GestureDescription.Builder()
                        .addStroke(stroke).build();
                boolean accepted=service.dispatchGesture(description,
                        new GestureResultCallback() {
                            @Override public void onCompleted(GestureDescription d) {
                                if(finished.get())return;
                                previous=stroke;
                                index++;
                                if(index==segments.size())finish(true);
                                else next();
                            }
                            @Override public void onCancelled(GestureDescription d) {
                                finish(false);
                            }
                        },MAIN);
                if(!accepted)finish(false);
                return accepted;
            } catch(RuntimeException e) {
                finish(false);
                return false;
            }
        }

        void finish(boolean success) {
            if(finished.compareAndSet(false,true)&&listener!=null)
                listener.onComplete(success);
        }
    }

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        instance=this;
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }
    @Override public void onDestroy() {
        if(instance==this)instance=null;
        super.onDestroy();
    }
}
