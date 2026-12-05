package nl.dartspen.timeattack;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Explicitly consented screen-sharing session. The latest reduced-size
 * frame is held in RAM only; no recording files or network transmission. */
public final class LiveCaptureService extends Service {
    static final String STOP = "nl.dartspen.timeattack.STOP_LIVE";
    static final String GRANT = "projection_grant";
    private static volatile boolean running;
    private static volatile Frame latest;
    private static final String CHANNEL = "time_attack_live_capture";

    static final class Frame {
        final int[] pixels;
        final int width, height;
        final long at;
        Frame(int[] p,int w,int h,long t) {
            pixels=p; width=w; height=h; at=t;
        }
    }

    static boolean active() { return running; }
    static Frame frame() { return latest; }

    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private HandlerThread thread;
    private volatile boolean closed;
    private long lastFrameAt;
    private int width,height;
    private final MediaProjection.Callback callback = new MediaProjection.Callback() {
        @Override public void onStop() {
            running=false;
            latest=null;
            stopSelf();
        }
        @Override public void onCapturedContentResize(int w,int h) {
            // Fixed portrait coordinates are intentional. A changed aspect
            // ratio needs new consent/calibration, not distorted geometry.
            if (w>0 && h>0 && width>0 &&
                    Math.abs((double)w/h-(double)width/height)>.035) {
                running=false;
                latest=null;
                stopSelf();
            }
        }
    };

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent,int flags,int id) {
        if (intent==null || STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (projection!=null) return START_NOT_STICKY;
        Intent grant=intent.getParcelableExtra(GRANT);
        if (grant==null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            NotificationManager nm=getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL,
                    "Live screen capture",NotificationManager.IMPORTANCE_LOW));
            PendingIntent stop=PendingIntent.getService(this,91,
                    new Intent(this,LiveCaptureService.class).setAction(STOP),
                    PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            Notification n=new Notification.Builder(this,CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_menu_camera)
                    .setContentTitle("Time Attack Mini: screen sharing")
                    .setContentText("Local analysis only. Tap Stop sharing to end.")
                    .setOngoing(true)
                    .addAction(android.R.drawable.ic_menu_close_clear_cancel,
                            "Stop sharing",stop).build();
            if (Build.VERSION.SDK_INT>=29)
                startForeground(87043,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            else startForeground(87043,n);

            int[] size=SwipeStore.screen(this);
            width=Math.min(570,size[0]);
            height=Math.round(size[1]*width/(float)size[0]);
            if (height<width) throw new IllegalStateException("Portrait only");
            thread=new HandlerThread("Mini-live-frames");
            thread.start();
            Handler worker=new Handler(thread.getLooper());
            reader=ImageReader.newInstance(width,height,PixelFormat.RGBA_8888,3);
            reader.setOnImageAvailableListener(this::readFrame,worker);
            projection=getSystemService(MediaProjectionManager.class)
                    .getMediaProjection(Activity.RESULT_OK,grant);
            if(projection==null) throw new IllegalStateException("No projection");
            projection.registerCallback(callback,new Handler(getMainLooper()));
            display=projection.createVirtualDisplay("Mini local analysis",
                    width,height,getResources().getDisplayMetrics().densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.getSurface(),null,worker);
            running=true;
        } catch(RuntimeException e) {
            running=false;
            latest=null;
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void readFrame(ImageReader source) {
        try(Image image=source.acquireLatestImage()) {
            if (image==null || closed || !running) return;
            long now=SystemClock.elapsedRealtime();
            if(now-lastFrameAt<45L) return;
            Image.Plane plane=image.getPlanes()[0];
            if(plane.getPixelStride()!=4) return;
            ByteBuffer data=plane.getBuffer().order(ByteOrder.LITTLE_ENDIAN);
            int stride=plane.getRowStride(), offset=data.position();
            if((long)offset+(long)(height-1)*stride+width*4L>data.limit()) return;
            int[] pixels=new int[width*height];
            for(int y=0;y<height;y++) {
                int row=offset+y*stride;
                for(int x=0;x<width;x++) {
                    int rgba=data.getInt(row+x*4);
                    pixels[y*width+x]=0xff000000|((rgba&255)<<16)|
                            (rgba&0xff00)|((rgba>>>16)&255);
                }
            }
            if(!closed && running) {
                lastFrameAt=now;
                latest=new Frame(pixels,width,height,now);
            }
        } catch(RuntimeException ignored) {
            // A stale frame is never treated as a fresh observation.
        }
    }

    @Override public void onDestroy() {
        closed=true;
        running=false;
        latest=null;
        if(display!=null) {display.release();display=null;}
        if(reader!=null) {reader.close();reader=null;}
        if(projection!=null) {
            projection.unregisterCallback(callback);
            projection.stop();
            projection=null;
        }
        if(thread!=null) {thread.quitSafely();thread=null;}
        stopForeground(true);
        super.onDestroy();
    }
}
