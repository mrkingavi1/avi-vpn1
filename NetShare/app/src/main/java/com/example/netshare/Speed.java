package com.example.netshare;

import android.net.TrafficStats;
import android.os.Process;
import android.os.SystemClock;

/** Speed of this app's own traffic since the previous call. */
class Speed {
    private long rx = TrafficStats.getUidRxBytes(Process.myUid());
    private long tx = TrafficStats.getUidTxBytes(Process.myUid());
    private long time = SystemClock.elapsedRealtime();
    long down, up;   // bytes per second

    void measure() {
        long r = TrafficStats.getUidRxBytes(Process.myUid());
        long t = TrafficStats.getUidTxBytes(Process.myUid());
        long now = SystemClock.elapsedRealtime();
        long ms = Math.max(1, now - time);
        down = Math.max(0, r - rx) * 1000 / ms;
        up = Math.max(0, t - tx) * 1000 / ms;
        rx = r; tx = t; time = now;
    }

    /** Status bar icon that shows the number itself. */
    static android.graphics.drawable.Icon icon(long bytes) {
        boolean mb = bytes >= 1000 * 1024;
        String number = mb ? String.format(java.util.Locale.US, "%.1f", bytes / 1048576.0) : String.valueOf(bytes / 1024);
        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(bitmap);
        android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xFFFFFFFF);
        paint.setTextAlign(android.graphics.Paint.Align.CENTER);
        paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        paint.setTextSize(number.length() > 3 ? 44 : 56);
        canvas.drawText(number, 48, 50, paint);
        paint.setTextSize(36);
        canvas.drawText(mb ? "MB/s" : "KB/s", 48, 90, paint);
        return android.graphics.drawable.Icon.createWithBitmap(bitmap);
    }

    static String text(long bytes) {
        if (bytes >= 1024 * 1024) return String.format(java.util.Locale.US, "%.1f MB/s", bytes / 1048576.0);
        return bytes / 1024 + " KB/s";
    }
}
