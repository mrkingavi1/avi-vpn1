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

    static String text(long bytes) {
        if (bytes >= 1024 * 1024) return String.format(java.util.Locale.US, "%.1f MB/s", bytes / 1048576.0);
        return bytes / 1024 + " KB/s";
    }
}
