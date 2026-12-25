package com.example.netshare;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/** Wi-Fi Direct group and proxy, kept alive without the app on screen. */
public class ShareService extends Service {
    private static final int PORT = 8282;
    static volatile boolean sharing;
    static String ssid, password, error;

    private WifiP2pManager manager;
    private WifiP2pManager.Channel channel;
    private ProxyServer proxy;
    private PowerManager.WakeLock wake;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Speed speed;
    private final Runnable tick = new Runnable() {
        public void run() {
            speed.measure();
            String text = "Speed " + Speed.text((speed.down + speed.up) / 2);   // every byte passes through twice
            getSystemService(NotificationManager.class).notify(2, note(text));
            Overlay.update(ShareService.this, text);
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || "stop".equals(intent.getAction())) { stopSelf(); shutdown(); return START_NOT_STICKY; }
        if (sharing) return START_NOT_STICKY;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(2, note("..."), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            } else {
                startForeground(2, note("..."));
            }
            sharing = true;
            ssid = password = error = null;
            wake = ((PowerManager) getSystemService(POWER_SERVICE))
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "avi:share");
            wake.acquire();
            manager = (WifiP2pManager) getSystemService(WIFI_P2P_SERVICE);
            channel = manager.initialize(this, getMainLooper(), null);
            createGroup();
        } catch (Exception e) {
            fail(String.valueOf(e.getMessage()));
        }
        return START_NOT_STICKY;
    }

    @SuppressWarnings("MissingPermission")
    private void createGroup() {
        WifiP2pManager.ActionListener result = new WifiP2pManager.ActionListener() {
            public void onSuccess() { handler.postDelayed(() -> showInfo(), 1500); }
            public void onFailure(int reason) { fail("Wi-Fi Direct (" + reason + ")"); }
        };
        String name = L.prefs(this).getString("name", "AvisNetwork");
        String pass = L.prefs(this).getString("pass", "");
        if (Build.VERSION.SDK_INT >= 29 && MainActivity.validName(name) && MainActivity.validPass(pass)) {
            manager.createGroup(channel, new WifiP2pConfig.Builder()
                    .setNetworkName("DIRECT-" + name).setPassphrase(pass).build(), result);
        } else {
            manager.createGroup(channel, result);
        }
    }

    @SuppressWarnings("MissingPermission")
    private void showInfo() {
        if (!sharing) return;
        manager.requestGroupInfo(channel, group -> {
            if (!sharing) return;
            if (group == null) { fail("Wi-Fi group"); return; }
            try {
                if (proxy == null) {
                    ProxyServer p = new ProxyServer(PORT, "192.168.49.");
                    p.start();
                    proxy = p;
                }
            } catch (Exception e) { fail("Proxy: " + e.getMessage()); return; }
            ssid = group.getNetworkName();
            password = group.getPassphrase();
            speed = new Speed();
            handler.post(tick);
        });
    }

    private void fail(String message) {
        stopSelf();
        shutdown();
        error = message;
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show();
    }

    private Notification note(String text) {
        Notification.Builder n;
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                    new NotificationChannel("share", "Sharing", NotificationManager.IMPORTANCE_LOW));
            n = new Notification.Builder(this, "share");
        } else {
            n = new Notification.Builder(this);
        }
        return n.setContentTitle("Avi's network sharing").setContentText(text)
                .setSmallIcon(R.drawable.ic_tile_share).setOnlyAlertOnce(true).build();
    }

    private void shutdown() {
        boolean was = sharing;
        sharing = false;
        ssid = password = null;
        handler.removeCallbacksAndMessages(null);
        if (proxy != null) { proxy.stop(); proxy = null; }
        if (was && channel != null) manager.removeGroup(channel, null);
        if (wake != null && wake.isHeld()) wake.release();
        if (!NetVpnService.running) Overlay.hide(this);
        stopForeground(true);
    }

    @Override
    public void onDestroy() { shutdown(); super.onDestroy(); }
}
