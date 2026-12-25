package com.example.netshare;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.*;
import java.net.*;

/** Looks for a newer release on GitHub and installs it over this app. */
public class Updater extends BroadcastReceiver {
    private static final String LATEST = "https://api.github.com/repos/mrkingavi1/avi-vpn1/releases/latest";
    private static final String APK = "https://github.com/mrkingavi1/avi-vpn1/releases/latest/download/avi-network.apk";

    static void check(Activity a, boolean tellIfNone) {
        new Thread(() -> {
            try {
                ByteArrayOutputStream all = new ByteArrayOutputStream();
                try (InputStream in = open(LATEST)) { copy(in, all); }
                int latest = Integer.parseInt(new JSONObject(all.toString("UTF-8")).getString("tag_name").substring(1));
                @SuppressWarnings("deprecation")
                int mine = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionCode;
                if (latest > mine) a.runOnUiThread(() -> ask(a));
                else if (tellIfNone) say(a, L.t(a, "You have the latest version",
                        "আপনার app নতুনই আছে", "आपका app नया ही है"));
            } catch (Exception e) {
                if (tellIfNone) say(a, L.t(a, "Could not check for update",
                        "Update দেখা যায়নি", "Update जाँच नहीं हो सकी"));
            }
        }).start();
    }

    private static void ask(Activity a) {
        if (a.isFinishing() || a.isDestroyed()) return;
        new AlertDialog.Builder(a)
                .setTitle(L.t(a, "New version available", "নতুন version এসেছে", "नया version आया है"))
                .setPositiveButton("Update", (d, w) -> install(a))
                .setNegativeButton(L.t(a, "Later", "পরে", "बाद में"), null)
                .show();
    }

    private static void install(Activity a) {
        say(a, L.t(a, "Downloading...", "নামানো হচ্ছে...", "डाउनलोड हो रहा है..."));
        Context c = a.getApplicationContext();
        new Thread(() -> {
            try {
                PackageInstaller installer = c.getPackageManager().getPackageInstaller();
                int id = installer.createSession(new PackageInstaller.SessionParams(
                        PackageInstaller.SessionParams.MODE_FULL_INSTALL));
                try (PackageInstaller.Session session = installer.openSession(id)) {
                    try (InputStream in = open(APK); OutputStream out = session.openWrite("apk", 0, -1)) {
                        copy(in, out);
                        session.fsync(out);
                    }
                    Intent done = new Intent(c, Updater.class);
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT
                            | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                    session.commit(PendingIntent.getBroadcast(c, id, done, flags).getIntentSender());
                }
            } catch (Exception e) {
                say(a, "Update: " + e.getMessage());
            }
        }).start();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onReceive(Context context, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            Toast.makeText(context, "Update: " + intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE),
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Direct first; a phone that only has the shared net goes through the sharing phone. */
    private static InputStream open(String url) throws IOException {
        try {
            return read(url, Proxy.NO_PROXY);
        } catch (IOException e) {
            if (!NetVpnService.linked) throw e;
            return read(url, new Proxy(Proxy.Type.HTTP, new InetSocketAddress("192.168.49.1", 8282)));
        }
    }

    private static InputStream read(String url, Proxy proxy) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection(proxy);
        h.setConnectTimeout(8000);
        h.setReadTimeout(30000);
        if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
        return h.getInputStream();
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] data = new byte[16384];
        int n;
        while ((n = in.read(data)) != -1) out.write(data, 0, n);
    }

    private static void say(Activity a, String text) {
        a.runOnUiThread(() -> Toast.makeText(a, text, Toast.LENGTH_LONG).show());
    }
}
