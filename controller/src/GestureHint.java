package app.ruiz.framecontroller;

import android.accessibilityservice.AccessibilityService;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

/** A small arrow in the bottom-right corner of the screen confirms which way a swipe was read. */
final class GestureHint {
    private static final long SHOWN_MS = 450;
    private static final long FADE_MS = 250;
    private static final int SIZE_DP = 44;
    private static final int MARGIN_DP = 24;
    private final AccessibilityService service;
    private TextView view;

    GestureHint(AccessibilityService service) {
        this.service = service;
    }

    void show(FrameKeyMap.Arrow arrow) {
        WindowManager windows = service.getSystemService(WindowManager.class);
        float density = service.getResources().getDisplayMetrics().density;
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                Math.round(SIZE_DP * density), Math.round(SIZE_DP * density),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.setTitle("FrameGestureHint");
        params.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        params.x = params.y = Math.round(MARGIN_DP * density);
        try {
            if (view == null) {
                view = arrowView();
                windows.addView(view, params);
            } else {
                windows.updateViewLayout(view, params);
            }
        } catch (RuntimeException error) {
            Log.w("FrameController", "Gesture hint unavailable", error);
            view = null;
            return;
        }
        view.setText(glyph(arrow));
        view.animate().cancel();
        view.setAlpha(1f);
        view.animate().alpha(0f).setStartDelay(SHOWN_MS).setDuration(FADE_MS)
                .withEndAction(this::hide).start();
    }

    void hide() {
        if (view == null) return;
        view.animate().cancel();
        try {
            service.getSystemService(WindowManager.class).removeView(view);
        } catch (RuntimeException error) {
            Log.w("FrameController", "Gesture hint already gone", error);
        }
        view = null;
    }

    private TextView arrowView() {
        TextView text = new TextView(service);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(0x99000000);
        text.setBackground(dot);
        text.setGravity(Gravity.CENTER);
        text.setTextColor(0xFFFFFFFF);
        text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 24);
        return text;
    }

    private static String glyph(FrameKeyMap.Arrow arrow) {
        switch (arrow) {
            case UP: return "\u2191";
            case DOWN: return "\u2193";
            case LEFT: return "\u2190";
            default: return "\u2192";
        }
    }
}
