package com.example.netshare;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.widget.Toast;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.Socket;

public class NetVpnService extends VpnService {
    private ParcelFileDescriptor tun;
    private Tunnel tunnel;
    static volatile boolean running, linked;   // linked: the sharing phone answers
    private Hold hold;
    private int seconds;
    private final android.os.Handler ticker = new android.os.Handler(android.os.Looper.getMainLooper());
    private Speed speed;
    private final Runnable tick = new Runnable() {
        public void run() {
            speed.measure();
            if (seconds++ % 5 == 0) new Thread(NetVpnService.this::probe).start();
            getSystemService(NotificationManager.class).notify(1,
                    note("Download " + Speed.text(speed.down) + "   Upload " + Speed.text(speed.up)));
            Overlay.update(NetVpnService.this, "\u2193 " + Speed.text(speed.down) + "  \u2191 " + Speed.text(speed.up));
            ticker.postDelayed(this, 1000);
        }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) {
            L.prefs(this).edit().putBoolean("vpnWanted", false).apply();
            shutdown(); stopSelf(); return START_NOT_STICKY;
        }
        // a null intent means the phone killed the app and is bringing it back
        if (intent == null && !L.prefs(this).getBoolean("vpnWanted", false)) { stopSelf(); return START_NOT_STICKY; }
        if (tun != null) return START_STICKY;
        try {
            showNotification();   // must come first after startForegroundService
            Network wifi = wifiNetwork();
            if (wifi == null) throw new IOException("Wi-Fi connected na");
            Builder builder = new Builder().setSession("Avi's network").setMtu(1500)
                    .addAddress("10.8.0.2", 32).addRoute("0.0.0.0", 0).addDnsServer("8.8.8.8")
                    .setBlocking(true);
            builder.addDisallowedApplication(getPackageName());
            tun = builder.establish();
            if (tun == null) throw new IOException("VPN permission nai");
            setUnderlyingNetworks(new Network[]{wifi});
            running = true;
            hold = new Hold(this);
            seconds = 0;
            L.prefs(this).edit().putBoolean("vpnWanted", true).apply();
            speed = new Speed();
            ticker.postDelayed(tick, 1000);

            FileInputStream in = new FileInputStream(tun.getFileDescriptor());
            FileOutputStream out = new FileOutputStream(tun.getFileDescriptor());
            Tunnel t = new Tunnel(new Tunnel.Link() {
                public Socket open() throws IOException {
                    Network now = wifiNetwork();   // Wi-Fi gets a new Network after a reconnect
                    if (now == null) throw new IOException("Wi-Fi nai");
                    Socket s = new Socket();
                    now.bindSocket(s);
                    s.connect(new InetSocketAddress("192.168.49.1", 8282), 10000);
                    return s;
                }
                public synchronized void write(byte[] packet) {
                    try { out.write(packet); } catch (IOException ignored) { }
                }
            });
            tunnel = t;
            new Thread(() -> {
                byte[] buf = new byte[32767];
                try {
                    int n;
                    while ((n = in.read(buf)) >= 0) if (n > 0) t.packet(buf, n);
                } catch (Exception ignored) { }
            }).start();
        } catch (Exception e) {
            Toast.makeText(this, "VPN error: " + e.getMessage(), Toast.LENGTH_LONG).show();
            shutdown();
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    private void probe() {
        Network now = wifiNetwork();
        boolean ok = false;
        if (now != null) {
            try (Socket s = new Socket()) {
                now.bindSocket(s);
                s.connect(new InetSocketAddress("192.168.49.1", 8282), 3000);
                ok = true;
            } catch (IOException ignored) { }
        }
        linked = ok && running;
        if (now != null && running) setUnderlyingNetworks(new Network[]{now});
    }

    private Network wifiNetwork() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities c = cm.getNetworkCapabilities(n);
            if (c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    && !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return n;
        }
        return null;
    }

    private void showNotification() {
        startForeground(1, note("Speed mapa hocche..."));
    }

    private Notification note(String text) {
        Notification.Builder n;
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                    new NotificationChannel("vpn", "VPN", NotificationManager.IMPORTANCE_LOW));
            n = new Notification.Builder(this, "vpn");
        } else {
            n = new Notification.Builder(this);
        }
        n.setContentTitle(linked ? "Avi's network connected" : "Avi's network waiting")
                .setContentText(text).setOnlyAlertOnce(true);
        if (speed == null) n.setSmallIcon(R.drawable.ic_tile); else n.setSmallIcon(Speed.icon(speed.down));
        return n.build();
    }

    private void shutdown() {
        running = false;
        linked = false;
        speed = null;
        if (hold != null) { hold.release(); hold = null; }
        ticker.removeCallbacks(tick);
        if (!ShareService.sharing) Overlay.hide(this);
        if (tunnel != null) { tunnel.stop(); tunnel = null; }
        try { if (tun != null) tun.close(); } catch (IOException ignored) { }
        tun = null;
        stopForeground(true);
    }

    @Override
    public void onRevoke() {
        L.prefs(this).edit().putBoolean("vpnWanted", false).apply();
        shutdown(); stopSelf();
    }

    @Override
    public void onDestroy() { shutdown(); super.onDestroy(); }
}
