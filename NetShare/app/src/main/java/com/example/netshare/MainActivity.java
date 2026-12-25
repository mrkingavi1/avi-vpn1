package com.example.netshare;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    static String pending;   // action a quick settings button could not do by itself
    private TextView status, shareState, vpnState;
    private Button battery;
    private EditText nameBox, passBox;
    private String message = "";
    private final Handler ticker = new Handler(Looper.getMainLooper());
    private final Runnable refresh = new Runnable() {
        public void run() { showStatus(); ticker.postDelayed(this, 1000); }
    };

    static boolean validName(String s) { return s.matches("[A-Za-z0-9]{2}[ -~]{0,23}"); }
    static boolean validPass(String s) { return s.matches("[ -~]{8,63}"); }

    static String sharePermission() {
        return Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.NEARBY_WIFI_DEVICES : Manifest.permission.ACCESS_FINE_LOCATION;
    }

    private String t(String en, String bn, String hi) { return L.t(this, en, bn, hi); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 48, 48, 48);
        shareState = card(root);
        vpnState = card(root);
        battery = new Button(this);
        battery.setText(t("Keep running in background (tap to allow)",
                "Background-এ চালু রাখতে Allow করুন", "Background में चालू रखने के लिए Allow करें"));
        battery.setAllCaps(false);
        battery.setOnClickListener(v -> allowBackground());
        root.addView(battery);
        label(root, t("Wi-Fi name, after DIRECT- (Android 10+)",
                "Wi-Fi নাম, DIRECT- এর পরের অংশ (Android 10+)",
                "Wi-Fi नाम, DIRECT- के बाद (Android 10+)"));
        nameBox = field(root, L.prefs(this).getString("name", "AvisNetwork"));
        label(root, t("Password (8 to 63, or leave empty for automatic)",
                "Password (৮ থেকে ৬৩ অক্ষর, ফাঁকা রাখলে নিজে থেকে হবে)",
                "Password (8 से 63, खाली छोड़ें तो अपने आप)"));
        passBox = field(root, L.prefs(this).getString("pass", ""));
        button(root, t("Start Sharing", "Net শেয়ার শুরু করুন", "Net शेयर शुरू करें"), this::startShare);
        button(root, t("Stop Sharing", "শেয়ার বন্ধ করুন", "शेयर बंद करें"), this::stopShare);
        button(root, t("Connect VPN", "VPN Connect করুন", "VPN Connect करें"), this::connectVpn);
        button(root, t("Disconnect VPN", "VPN Disconnect করুন", "VPN Disconnect करें"), () ->
                startService(new Intent(this, NetVpnService.class).setAction("stop")));
        status = new TextView(this);
        status.setTextSize(18);
        status.setTextIsSelectable(true);
        root.addView(status);
        button(root, t("Help / Support", "সাহায্য / Support", "मदद / Support"), this::help);
        button(root, t("Visit Website", "Website দেখুন", "Website देखें"), () -> visit(Links.WEBSITE));
        button(root, t("Subscribe on YouTube", "YouTube-এ Subscribe করুন", "YouTube पर Subscribe करें"), this::subscribe);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        if (state == null) Updater.check(this, false);
        if (state == null && Build.VERSION.SDK_INT >= 33 && pending == null
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 3);
        }
    }

    private void label(LinearLayout root, String text) {
        TextView v = new TextView(this);
        v.setText(text);
        root.addView(v);
    }

    private TextView card(LinearLayout root) {
        TextView v = new TextView(this);
        v.setTextSize(18);
        v.setTextColor(0xFFFFFFFF);
        v.setPadding(32, 24, 32, 24);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, 0, 0, 16);
        root.addView(v, p);
        return v;
    }

    private void paint(TextView v, String text, int color) {
        if (!text.contentEquals(v.getText())) v.setText(text);
        v.setBackgroundColor(color);
    }

    private void showCards() {
        int green = 0xFF0B7A53, orange = 0xFFB45F06, grey = 0xFF616161;
        String share = t("Sharing: ", "শেয়ার: ", "शेयर: ");
        if (ShareService.ssid != null) {
            paint(shareState, share + "\u25CF Active \u00B7 " + ShareService.clients + " "
                    + t("phone connected", "টা ফোন connected", "फ़ोन connected"), green);
        } else if (ShareService.sharing) {
            paint(shareState, share + t("Starting...", "চালু হচ্ছে...", "शुरू हो रहा है..."), orange);
        } else {
            paint(shareState, share + "\u25CB Inactive", grey);
        }
        if (NetVpnService.linked) paint(vpnState, "VPN: \u25CF Connected", green);
        else if (NetVpnService.running) paint(vpnState, "VPN: " + t("Waiting for sharing phone",
                "শেয়ার করা ফোন পাওয়া যাচ্ছে না", "शेयर करने वाला फ़ोन नहीं मिला"), orange);
        else paint(vpnState, "VPN: \u25CB Inactive", grey);
        boolean free = ((android.os.PowerManager) getSystemService(POWER_SERVICE))
                .isIgnoringBatteryOptimizations(getPackageName());
        battery.setVisibility(free ? android.view.View.GONE : android.view.View.VISIBLE);
    }

    private void allowBackground() {
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    private EditText field(LinearLayout root, String text) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setText(text);
        root.addView(e);
        return e;
    }

    private void button(LinearLayout root, String text, Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(v -> action.run());
        root.addView(b);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, t("Language", "ভাষা", "भाषा"));
        menu.add(0, 2, 0, t("Speed on screen", "Screen-এ speed দেখান", "Screen पर speed दिखाएँ"))
                .setCheckable(true).setChecked(L.prefs(this).getBoolean("overlay", false));
        menu.add(0, 3, 0, t("Help / Support", "সাহায্য / Support", "मदद / Support"));
        menu.add(0, 4, 0, t("Visit Website", "Website দেখুন", "Website देखें"));
        menu.add(0, 5, 0, "YouTube Subscribe");
        menu.add(0, 6, 0, t("Check update", "Update দেখুন", "Update देखें"));
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case 1:
                new AlertDialog.Builder(this).setTitle(t("Language", "ভাষা", "भाषा"))
                        .setItems(new String[]{"English", "বাংলা", "हिन्दी"}, (d, which) -> {
                            save();
                            L.prefs(this).edit().putInt("lang", which).apply();
                            recreate();
                        }).show();
                return true;
            case 2: toggleOverlay(item); return true;
            case 3: help(); return true;
            case 4: visit(Links.WEBSITE); return true;
            case 5: subscribe(); return true;
            case 6: Updater.check(this, true); return true;
            default: return super.onOptionsItemSelected(item);
        }
    }

    private void toggleOverlay(MenuItem item) {
        boolean on = !item.isChecked();
        item.setChecked(on);
        L.prefs(this).edit().putBoolean("overlay", on).apply();
        if (!on) Overlay.hide(this);
        else if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, t("Allow \"Display over other apps\"",
                    "\"Display over other apps\" Allow করুন", "\"Display over other apps\" Allow करें"),
                    Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        }
    }

    private void visit(String url) {
        if (url.isEmpty()) {
            Toast.makeText(this, t("Link coming soon", "Link শীঘ্রই আসছে", "Link जल्द आएगा"), Toast.LENGTH_SHORT).show();
            return;
        }
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (Exception e) { Toast.makeText(this, url, Toast.LENGTH_LONG).show(); }
    }

    private void subscribe() {
        String url = Links.YOUTUBE;
        visit(url.isEmpty() ? url : url + (url.contains("?") ? "&" : "?") + "sub_confirmation=1");
    }

    private void help() {
        new AlertDialog.Builder(this)
                .setTitle(t("Help / Support", "সাহায্য / Support", "मदद / Support"))
                .setMessage(t(
                        "Phone sharing net:\n1. Turn on Wi-Fi and Location\n2. Tap Start Sharing\n\n"
                        + "Phone receiving net (with app):\n1. Join the shown Wi-Fi, proxy None\n2. Tap Connect VPN\n\n"
                        + "Without app:\nWi-Fi setting > Advanced > Proxy > Manual\nHost: 192.168.49.1  Port: 8282",
                        "Net দিবে যে ফোন:\n১. Wi-Fi ও Location ON করুন\n২. শেয়ার শুরু করুন\n\n"
                        + "Net নিবে যে ফোন (app দিয়ে):\n১. দেখানো Wi-Fi তে connect করুন, Proxy None\n২. VPN Connect চাপুন\n\n"
                        + "App ছাড়া:\nWi-Fi setting > Advanced > Proxy > Manual\nHost: 192.168.49.1  Port: 8282",
                        "Net देने वाला फ़ोन:\n1. Wi-Fi और Location ON करें\n2. शेयर शुरू करें\n\n"
                        + "Net लेने वाला फ़ोन (app से):\n1. दिखाए गए Wi-Fi से जुड़ें, Proxy None\n2. VPN Connect दबाएँ\n\n"
                        + "बिना app:\nWi-Fi setting > Advanced > Proxy > Manual\nHost: 192.168.49.1  Port: 8282"))
                .setPositiveButton("OK", null)
                .show();
    }

    private void save() {
        L.prefs(this).edit().putString("name", nameBox.getText().toString().trim())
                .putString("pass", passBox.getText().toString()).apply();
    }

    private void startShare() {
        String name = nameBox.getText().toString().trim();
        String pass = passBox.getText().toString();
        if (!pass.isEmpty() && (!validPass(pass) || !validName(name))) {
            message = t("Name must start with 2 English letters or digits; password 8 to 63",
                    "নামের প্রথম ২টা ইংরেজি অক্ষর/সংখ্যা হতে হবে; password ৮ থেকে ৬৩",
                    "नाम के पहले 2 अंग्रेज़ी अक्षर/अंक; password 8 से 63");
            showStatus();
            return;
        }
        save();
        message = "";
        if (checkSelfPermission(sharePermission()) != PackageManager.PERMISSION_GRANTED) {
            String[] ask = Build.VERSION.SDK_INT >= 33 ? new String[]{sharePermission()}
                    : new String[]{sharePermission(), Manifest.permission.ACCESS_COARSE_LOCATION};
            requestPermissions(ask, 1);
            return;
        }
        Intent i = new Intent(this, ShareService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
    }

    private void stopShare() {
        if (ShareService.sharing) startService(new Intent(this, ShareService.class).setAction("stop"));
        ShareService.error = null;
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        if (request == 1 && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) startShare();
    }

    private void connectVpn() {
        Intent ask = VpnService.prepare(this);
        if (ask != null) startActivityForResult(ask, 2); else startVpn();
    }

    private void startVpn() {
        Intent i = new Intent(this, NetVpnService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request == 2 && result == RESULT_OK) startVpn();
    }

    private void showStatus() {
        showCards();
        StringBuilder s = new StringBuilder();
        if (ShareService.ssid != null) {
            s.append("Wi-Fi: ").append(ShareService.ssid)
                    .append("\nPassword: ").append(ShareService.password)
                    .append("\nProxy host: 192.168.49.1\nProxy port: 8282\n");
        } else if (ShareService.sharing) {
            s.append(t("Starting...", "চালু হচ্ছে...", "शुरू हो रहा है...")).append('\n');
        } else if (ShareService.error != null) {
            s.append(t("Failed, check Wi-Fi: ", "হয়নি, Wi-Fi দেখুন: ", "नहीं हुआ, Wi-Fi देखें: "))
                    .append(ShareService.error).append('\n');
        }
        s.append(message);
        if (!s.toString().contentEquals(status.getText())) status.setText(s.toString());
    }

    @Override
    protected void onResume() {
        super.onResume();
        ticker.post(refresh);
        String action = pending;
        pending = null;
        if ("share".equals(action)) startShare();
        else if ("vpn".equals(action)) connectVpn();
    }

    @Override
    protected void onPause() {
        ticker.removeCallbacks(refresh);
        super.onPause();
    }
}
