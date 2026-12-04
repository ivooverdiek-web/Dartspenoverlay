package nl.dartspen.timeattack;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/** Optional two-touch, no-game-interaction calibration for alternate board
 * themes. The app does not record or replay any taps from this overlay. */
final class BoardCalibrationView extends View {
    interface Listener {
        void onCalibrated(float cx, float cy, float radiusFraction);
        void onCancelled();
    }

    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Listener callback;
    private final int[] fullScreen;
    private final int[] origin = new int[2];
    private float centreX, centreY;
    private boolean centreSet;

    BoardCalibrationView(Context context, Listener callback) {
        super(context);
        this.callback = callback;
        fullScreen = SwipeStore.screen(context);
        setContentDescription(
                "Tap centre of dartboard, then outside rim. X cancels calibration.");
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(0x2A000000);
        ink.setColor(0xFFEBFCFF);
        ink.setTypeface(Typeface.DEFAULT_BOLD);
        ink.setTextSize(dp(17));
        canvas.drawText(centreSet
                ? "2/2: Tap the OUTER RIM of the board"
                : "1/2: Tap the CENTRE of the board",
                dp(10), dp(105), ink);
        ink.setTextSize(dp(11));
        canvas.drawText("Mark the board after it has fully zoomed in.",
                dp(10), dp(126), ink);

        ink.setColor(0xFF991B1B);
        canvas.drawRoundRect(getWidth() - dp(65), dp(18),
                getWidth() - dp(8), dp(72), dp(8), dp(8), ink);
        ink.setColor(0xFFFFFFFF);
        ink.setTextSize(dp(19));
        canvas.drawText("×", getWidth() - dp(40), dp(53), ink);

        if (centreSet) {
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeWidth(dp(2));
            ink.setColor(0xFF22D3EE);
            canvas.drawCircle(centreX, centreY, dp(18), ink);
            canvas.drawLine(centreX - dp(26), centreY,
                    centreX + dp(26), centreY, ink);
            canvas.drawLine(centreX, centreY - dp(26),
                    centreX, centreY + dp(26), ink);
            ink.setStyle(Paint.Style.FILL);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() != MotionEvent.ACTION_UP) return true;
        float x = event.getX(), y = event.getY();
        if (x > getWidth() - dp(72) && y < dp(85)) {
            callback.onCancelled();
            return true;
        }
        if (!centreSet) {
            centreSet = true;
            centreX = x;
            centreY = y;
            invalidate();
            return true;
        }
        float radius = (float)Math.hypot(x - centreX, y - centreY);
        if (radius < Math.max(dp(30), fullScreen[0] * .10f) ||
                radius > fullScreen[0] * .62f) {
            android.widget.Toast.makeText(getContext(),
                    "Tap the OUTSIDE of the circular dartboard",
                    android.widget.Toast.LENGTH_SHORT).show();
            return true;
        }
        getLocationOnScreen(origin);
        float cx = (centreX + origin[0]) / fullScreen[0];
        float cy = (centreY + origin[1]) / fullScreen[1];
        if (cx < .02f || cx > .98f || cy < .02f || cy > .98f) {
            callback.onCancelled();
            return true;
        }
        callback.onCalibrated(cx, cy, radius / fullScreen[0]);
        return true;
    }
}
