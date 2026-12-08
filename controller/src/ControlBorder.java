package app.ruiz.framecontroller;

import android.accessibilityservice.AccessibilityService;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;

/** The screen edge glows while control mode turns swipes into arrows. */
final class ControlBorder {
    private static final int COLOR = 0xCC4FC3F7;
    private static final float WIDTH_DP = 4;
    private final AccessibilityService service;
    private View view;

    ControlBorder(AccessibilityService service) {
        this.service = service;
    }

    void show() {
        if (view != null) return;
        GradientDrawable edge = new GradientDrawable();
        edge.setStroke(Math.round(WIDTH_DP * service.getResources().getDisplayMetrics().density), COLOR);
        View border = new View(service);
        border.setBackground(edge);
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        params.setTitle("FrameControlBorder");
        try {
            service.getSystemService(WindowManager.class).addView(border, params);
            view = border;
        } catch (RuntimeException error) {
            Log.w("FrameController", "Control mode border unavailable", error);
        }
    }

    void hide() {
        if (view == null) return;
        try {
            service.getSystemService(WindowManager.class).removeView(view);
        } catch (RuntimeException error) {
            Log.w("FrameController", "Control mode border already gone", error);
        }
        view = null;
    }
}
