package nl.dartspen.timeattack;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;

/** One-time, opt-in full-screen touch capture. It never forwards touch to the game. */
final class GestureCaptureView extends View {
    interface Listener {
        void onCaptured(GestureStore.Gesture gesture);
        void onCancelled();
    }

    private final Listener listener;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArrayList<PointF> samples = new ArrayList<>();
    private final ArrayList<Long> times = new ArrayList<>();
    private int pointer = -1;
    private long downTime;
    private boolean cancelTouch;

    GestureCaptureView(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setContentDescription("Record a tap or swipe anywhere. Cancel button at top right.");
        setBackgroundColor(0x770F172A);
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        paint.setTextSize(dp(17));
        paint.setFakeBoldText(true);
        canvas.drawText("RECORD YOUR TAP OR SWIPE", dp(14), dp(44), paint);
        paint.setFakeBoldText(false);
        paint.setTextSize(dp(12));
        canvas.drawText("Touch the same spot / swipe you want repeated.", dp(14), dp(68), paint);
        paint.setColor(0xFFFCA5A5);
        paint.setTextSize(dp(14));
        canvas.drawText("CANCEL", getWidth()-dp(87), dp(42), paint);
        if (!samples.isEmpty()) {
            Path path = new Path();
            PointF first = samples.get(0);
            path.moveTo(first.x*getWidth(),first.y*getHeight());
            for(int i=1;i<samples.size();i++) {
                PointF p = samples.get(i);
                path.lineTo(p.x*getWidth(),p.y*getHeight());
            }
            paint.setColor(0xFFFACC15);
            paint.setStrokeWidth(dp(3));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawPath(path,paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(first.x*getWidth(), first.y*getHeight(),dp(7),paint);
        }
    }

    private void sample(float x,float y,long eventTime,boolean force) {
        if (getWidth() < 1 || getHeight() < 1) return;
        PointF p=new PointF(Math.max(0f,Math.min(1f,x/getWidth())),
                Math.max(0f,Math.min(1f,y/getHeight())));
        long at=Math.max(0L,eventTime-downTime);
        if (!samples.isEmpty()) {
            long last=times.get(times.size()-1);
            at=Math.max(at,last);
            PointF prev=samples.get(samples.size()-1);
            float distance=(float)Math.hypot((p.x-prev.x)*getWidth(),
                    (p.y-prev.y)*getHeight());
            if (!force && at-last<40 && distance<dp(1))return;
        }
        if(samples.size()>=200) {
            if(force) {
                int last=samples.size()-1;
                samples.set(last,p);
                times.set(last,at);
            }
            return;
        }
        samples.add(p);
        times.add(at);
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch(event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                cancelTouch=event.getY() < dp(80) &&
                        event.getX() > getWidth()-dp(115);
                pointer=event.getPointerId(0);
                downTime=event.getEventTime();
                samples.clear();
                times.clear();
                if(!cancelTouch)sample(event.getX(),event.getY(),downTime,false);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                pointer=-1;
                samples.clear();
                times.clear();
                post(listener::onCancelled);
                return true;
            case MotionEvent.ACTION_MOVE:
                if(pointer<0 || cancelTouch)return true;
                int index=event.findPointerIndex(pointer);
                if(index<0)return true;
                for(int h=0;h<event.getHistorySize();h++) {
                    sample(event.getHistoricalX(index,h),
                            event.getHistoricalY(index,h),
                            event.getHistoricalEventTime(h),false);
                }
                sample(event.getX(index),event.getY(index),event.getEventTime(),false);
                return true;
            case MotionEvent.ACTION_UP:
                if(cancelTouch || pointer<0) {
                    pointer=-1;
                    post(listener::onCancelled);
                    return true;
                }
                int upIndex=event.findPointerIndex(pointer);
                if(upIndex<0) {
                    pointer=-1;
                    post(listener::onCancelled);
                    return true;
                }
                sample(event.getX(upIndex),event.getY(upIndex),
                        event.getEventTime(),true);
                long elapsed=event.getEventTime()-downTime;
                if(samples.isEmpty() || elapsed>30000L) {
                    pointer=-1;
                    post(listener::onCancelled);
                    return true;
                }
                // A tiny movement is a TAP: one stationary path point.
                float length=0f;
                for(int i=1;i<samples.size();i++) {
                    PointF a=samples.get(i-1),b=samples.get(i);
                    length+=(float)Math.hypot((b.x-a.x)*getWidth(),
                            (b.y-a.y)*getHeight());
                }
                ArrayList<PointF> actual=new ArrayList<>(samples);
                ArrayList<Long> capturedTimes=new ArrayList<>(times);
                long duration=Math.max(50L,elapsed);
                if(length<dp(10)) {
                    PointF last=actual.get(actual.size()-1);
                    actual.clear();
                    actual.add(last);
                    capturedTimes.clear();
                    capturedTimes.add(0L);
                    duration=Math.max(60L,Math.min(250L,duration));
                }
                int[] location=new int[2];
                getLocationOnScreen(location);
                GestureStore.Gesture captured=new GestureStore.Gesture(actual,
                        capturedTimes,duration,getWidth(),getHeight(),
                        location[0],location[1]);
                pointer=-1;
                post(() -> listener.onCaptured(captured));
                return true;
            default:
                return true;
        }
    }
}
