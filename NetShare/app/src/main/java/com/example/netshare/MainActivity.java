package com.example.netshare;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.VpnService;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {
    private static final int PORT = 8282;
    static volatile boolean sharing;
    static String pending;   // action asked for by a quick settings tile
    private final Handler ticker = new Handler(android.os.Looper.getMainLooper());
    private Speed speed;
    private final Runnable tick = new Runnable() {
        public void run() {
            speed.measure();
            showSpeed((speed.down + speed.up) / 2);   // every byte passes through twice
            ticker.postDelayed(this, 1000);
        }
    };
    private WifiP2pManager manager;
    private WifiP2pManager.Channel channel;
    private ProxyServer proxy;
    private TextView status;
    private EditText nameBox, passBox;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        manager = (WifiP2pManager) getSystemService(WIFI_P2P_SERVICE);
        if (manager != null) channel = manager.initialize(this, getMainLooper(), null);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 96, 48, 48);
        Button start = new Button(this);
        start.setText("Start Sharing (net dibo)");
        start.setOnClickListener(v -> begin());
        Button stop = new Button(this);
        stop.setText("Stop");
        stop.setOnClickListener(v -> end());
        Button connect = new Button(this);
        connect.setText("Connect (net nebo)");
        connect.setOnClickListener(v -> connectVpn());
        Button disconnect = new Button(this);
        disconnect.setText("Disconnect");
        disconnect.setOnClickListener(v -> {
            startService(new Intent(this, NetVpnService.class).setAction("stop"));
            status.setText("Disconnected");
        });
        status = new TextView(this);
        status.setTextSize(18);
        status.setTextIsSelectable(true);
        android.content.SharedPreferences saved = getPreferences(MODE_PRIVATE);
        TextView prefix = new TextView(this);
        prefix.setText("Wi-Fi name: DIRECT- er por ja likhben (Android 10+)");
        nameBox = new EditText(this);
        nameBox.setSingleLine(true);
        nameBox.setHint("AvisNetwork");
        nameBox.setText(saved.getString("name", "AvisNetwork"));
        TextView passLabel = new TextView(this);
        passLabel.setText("Password (8 theke 63 ta English okkhor/songkha)");
        passBox = new EditText(this);
        passBox.setSingleLine(true);
        passBox.setText(saved.getString("pass", ""));
        root.addView(prefix);
        root.addView(nameBox);
        root.addView(passLabel);
        root.addView(passBox);
        root.addView(start);
        root.addView(stop);
        root.addView(connect);
        root.addView(disconnect);
        Button help = new Button(this);
        help.setText("Help / Support");
        help.setOnClickListener(v -> new android.app.AlertDialog.Builder(this)
                .setTitle("Help / Support")
                .setMessage("Net dibe je phone:\n1. Wi-Fi ar Location ON korun\n2. Start Sharing chapun\n3. App samne khola rakhun\n\n"
                        + "Net nibe je phone (app diye):\n1. Dekhano Wi-Fi te connect korun, Proxy None rakhun\n2. App-e Connect chapun, VPN permission din\n\n"
                        + "App chara:\n1. Wi-Fi te connect korun\n2. Wi-Fi setting > Advanced > Proxy > Manual\n3. Host: 192.168.49.1, Port: 8282\nShudhu browser ar kichu app e net cholbe. Onno Wi-Fi te jete Proxy abar None korun.\n\n"
                        + "Kaj na korle: dui phone-ei Stop/Disconnect chepe, Wi-Fi off-on kore abar chesta korun.")
                .setPositiveButton("OK", null)
                .show());
        root.addView(help);
        root.addView(status);
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        if (Build.VERSION.SDK_INT >= 33 && pending == null
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 3);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        String action = pending;
        pending = null;
        if ("share".equals(action)) begin();
        else if ("unshare".equals(action)) end();
        else if ("vpn".equals(action)) connectVpn();
    }

    private void connectVpn() {
        Intent ask = VpnService.prepare(this);
        if (ask != null) startActivityForResult(ask, 2); else startVpn();
    }

    private void showSpeed(long bytes) {
        android.app.NotificationManager nm = getSystemService(android.app.NotificationManager.class);
        android.app.Notification.Builder n;
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new android.app.NotificationChannel(
                    "share", "Sharing", android.app.NotificationManager.IMPORTANCE_LOW));
            n = new android.app.Notification.Builder(this, "share").setTimeoutAfter(5000);
        } else {
            n = new android.app.Notification.Builder(this);
        }
        nm.notify(2, n.setContentTitle("Avi's network sharing")
                .setContentText("Speed " + Speed.text(bytes))
                .setSmallIcon(R.drawable.ic_tile).setOnlyAlertOnce(true).setOngoing(true).build());
    }

    private void startVpn() {
        startService(new Intent(this, NetVpnService.class));
        status.setText("VPN cholche. Age theke sharing phone-er Wi-Fi te connected thakte hobe.");
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request == 2 && result == RESULT_OK) startVpn();
    }

    private void begin() {
        if (channel == null) { status.setText("Ei phone-e Wi-Fi Direct nai"); return; }
        String permission = Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.NEARBY_WIFI_DEVICES : Manifest.permission.ACCESS_FINE_LOCATION;
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            String[] ask = Build.VERSION.SDK_INT >= 33 ? new String[]{permission}
                    : new String[]{permission, Manifest.permission.ACCESS_COARSE_LOCATION};
            requestPermissions(ask, 1);
            status.setText("Permission din, tarpor abar Start chapun");
            return;
        }
        WifiP2pManager.ActionListener result = new WifiP2pManager.ActionListener() {
            public void onSuccess() { new Handler(getMainLooper()).postDelayed(() -> showInfo(), 1500); }
            public void onFailure(int reason) {
                status.setText("Failed (" + reason + "). Wi-Fi ON ache kina dekhun, Stop chepe abar Start din");
            }
        };
        if (Build.VERSION.SDK_INT < 29) {
            status.setText("Starting... (ei phone-e nijer name deya jay na)");
            manager.createGroup(channel, result);
            return;
        }
        String name = nameBox.getText().toString().trim();
        String pass = passBox.getText().toString();
        if (!name.matches("[A-Za-z0-9]{2}[ -~]{0,23}")) {
            status.setText("Name-er prothom 2 ta English okkhor/songkha, mot 25 tar beshi na");
            return;
        }
        if (!pass.matches("[ -~]{8,63}")) {
            status.setText("Password 8 theke 63 ta English okkhor/songkha din");
            return;
        }
        getPreferences(MODE_PRIVATE).edit().putString("name", name).putString("pass", pass).apply();
        status.setText("Starting...");
        WifiP2pConfig config = new WifiP2pConfig.Builder()
                .setNetworkName("DIRECT-" + name)
                .setPassphrase(pass)
                .build();
        manager.createGroup(channel, config, result);
    }

    @SuppressWarnings("MissingPermission")
    private void showInfo() {
        manager.requestGroupInfo(channel, group -> {
            if (group == null) { status.setText("Group paoa jay nai, abar try korun"); return; }
            try {
                if (proxy == null) {
                    ProxyServer p = new ProxyServer(PORT, "192.168.49.");
                    p.start();
                    proxy = p;
                    sharing = true;
                    speed = new Speed();
                    ticker.post(tick);
                }
            } catch (Exception e) { status.setText("Proxy error: " + e.getMessage()); return; }
            status.setText("Wi-Fi: " + group.getNetworkName()
                    + "\nPassword: " + group.getPassphrase()
                    + "\n\nOnno phone ei Wi-Fi te connect korun, tarpor:"
                    + "\n\nA) App thakle: Proxy None rekhe app-e Connect chapun"
                    + "\n\nB) App na thakle: Wi-Fi setting > Advanced > Proxy > Manual"
                    + "\nProxy host: 192.168.49.1"
                    + "\nProxy port: " + PORT);
        });
    }

    private void end() {
        sharing = false;
        ticker.removeCallbacks(tick);
        getSystemService(android.app.NotificationManager.class).cancel(2);
        if (proxy != null) { proxy.stop(); proxy = null; }
        if (channel != null) manager.removeGroup(channel, null);
        status.setText("Stopped");
    }

    @Override
    protected void onDestroy() {
        end();
        super.onDestroy();
    }
}
