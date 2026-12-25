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

/** Wi-Fi Direct group and proxy, kept alive without the app on screen. */
public class ShareService extends Service {
    private static final int PORT = 8282;
    static volatile boolean sharing;
    static String ssid, password, error;
    static int clients;
    private int misses;
    private boolean started;   // the group has worked at least once
    private final Runnable watch = new Runnable() {
        public void run() {
            // Connection info needs no location access, so it still answers with the app in the background.
            manager.requestConnectionInfo(channel, info -> {
                if (!sharing) return;
                if (info != null && info.groupFormed) {
                    misses = 0;
                    countClients();
                } else if (++misses >= 3) {   // really gone, make it again
                    misses = 0;
                    clients = 0;
                    createGroup();
                }
                handler.postDelayed(this, 5000);
            });
        }
    };

    @SuppressWarnings("MissingPermission")
    private void countClients() {
        try {
            manager.requestGroupInfo(channel, group -> {   // null when the phone hides it in the background
                if (!sharing || group == null) return;
                clients = group.getClientList().size();
                ssid = group.getNetworkName();
                password = group.getPassphrase();
            });
        } catch (SecurityException ignored) { }
    }

    private WifiP2pManager manager;
    private WifiP2pManager.Channel channel;
    private ProxyServer proxy;
    private Hold hold;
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
        if (intent != null && "stop".equals(intent.getAction())) {
            L.prefs(this).edit().putBoolean("shareWanted", false).apply();
            stopSelf(); shutdown(); return START_NOT_STICKY;
        }
        if (intent == null && !L.prefs(this).getBoolean("shareWanted", false)) { stopSelf(); return START_NOT_STICKY; }
        if (sharing) return START_STICKY;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(2, note("..."), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            } else {
                startForeground(2, note("..."));
            }
            sharing = true;
            ssid = password = error = null;
            hold = new Hold(this);
            L.prefs(this).edit().putBoolean("shareWanted", true).apply();
            manager = (WifiP2pManager) getSystemService(WIFI_P2P_SERVICE);
            channel = manager.initialize(this, getMainLooper(), null);
            // clear a group left over from before, then make ours
            manager.removeGroup(channel, new WifiP2pManager.ActionListener() {
                public void onSuccess() { if (sharing) createGroup(); }
                public void onFailure(int reason) { if (sharing) createGroup(); }
            });
        } catch (Exception e) {
            fail(String.valueOf(e.getMessage()));
        }
        return START_STICKY;
    }

    @SuppressWarnings("MissingPermission")
    private void createGroup() {
        WifiP2pManager.ActionListener result = new WifiP2pManager.ActionListener() {
            public void onSuccess() { handler.postDelayed(() -> showInfo(), 1500); }
            public void onFailure(int reason) {
                if (!started) fail("Wi-Fi Direct (" + reason + ")");   // later failures are retried by watch
            }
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
        manager.requestConnectionInfo(channel, info -> {
            if (!sharing) return;
            if (info == null || !info.groupFormed) {
                if (!started) fail("Wi-Fi group");
                return;
            }
            try {
                if (proxy == null) {
                    ProxyServer p = new ProxyServer(PORT, "192.168.49.");
                    p.start();
                    proxy = p;
                }
            } catch (Exception e) { fail("Proxy: " + e.getMessage()); return; }
            started = true;
            speed = new Speed();
            handler.removeCallbacks(tick);
            handler.post(tick);
            handler.removeCallbacks(watch);
            handler.postDelayed(watch, 5000);
            // Shown until the phone tells us the real values (it may hide them in the background).
            String name = L.prefs(this).getString("name", "AvisNetwork");
            String pass = L.prefs(this).getString("pass", "");
            boolean own = Build.VERSION.SDK_INT >= 29 && MainActivity.validName(name) && MainActivity.validPass(pass);
            ssid = own ? "DIRECT-" + name : "DIRECT-... (Wi-Fi list)";
            password = own ? pass : "(open the app and tap Stop, then Start)";
            countClients();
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
        n.setContentTitle("Avi's network sharing").setContentText(text).setOnlyAlertOnce(true);
        if (speed == null) n.setSmallIcon(R.drawable.ic_tile_share);
        else n.setSmallIcon(Speed.icon((speed.down + speed.up) / 2));
        return n.build();
    }

    private void shutdown() {
        boolean was = sharing;
        sharing = false;
        started = false;
        ssid = password = null;
        clients = 0;
        speed = null;
        handler.removeCallbacksAndMessages(null);
        if (proxy != null) { proxy.stop(); proxy = null; }
        if (was && channel != null) manager.removeGroup(channel, null);
        if (hold != null) { hold.release(); hold = null; }
        if (!NetVpnService.running) Overlay.hide(this);
        stopForeground(true);
    }

    @Override
    public void onDestroy() { shutdown(); super.onDestroy(); }
}
