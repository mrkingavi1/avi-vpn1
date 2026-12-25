package com.example.netshare;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;

/** Small speed label drawn over other apps. */
class Overlay {
    private static TextView view;

    static void update(Context context, String text) {
        Context c = context.getApplicationContext();
        if (!L.prefs(c).getBoolean("overlay", false) || !Settings.canDrawOverlays(c)) { hide(c); return; }
        try {
            if (view == null) {
                TextView v = new TextView(c);
                v.setTextColor(0xFFFFFFFF);
                v.setTextSize(11);
                v.setPadding(14, 2, 14, 2);
                v.setBackgroundColor(0xAA000000);
                WindowManager.LayoutParams p = new WindowManager.LayoutParams(-2, -2,
                        Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                                : WindowManager.LayoutParams.TYPE_PHONE,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                        PixelFormat.TRANSLUCENT);
                p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                p.alpha = 0.8f;
                ((WindowManager) c.getSystemService(Context.WINDOW_SERVICE)).addView(v, p);
                view = v;
            }
            view.setText(text);
        } catch (Exception ignored) { }
    }

    static void hide(Context context) {
        if (view == null) return;
        try {
            ((WindowManager) context.getApplicationContext().getSystemService(Context.WINDOW_SERVICE)).removeView(view);
        } catch (Exception ignored) { }
        view = null;
    }
}
