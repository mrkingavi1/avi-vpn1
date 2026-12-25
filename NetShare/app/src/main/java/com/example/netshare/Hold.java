package com.example.netshare;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.PowerManager;

/** Keeps the CPU and Wi-Fi awake while the screen is off. */
class Hold {
    private final PowerManager.WakeLock cpu;
    private final WifiManager.WifiLock wifi;

    @SuppressWarnings("deprecation")
    Hold(Context c) {
        cpu = ((PowerManager) c.getSystemService(Context.POWER_SERVICE))
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "avi:net");
        wifi = ((WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE))
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "avi:wifi");
        cpu.acquire();
        wifi.acquire();
    }

    void release() {
        if (cpu.isHeld()) cpu.release();
        if (wifi.isHeld()) wifi.release();
    }
}
