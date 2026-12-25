package com.example.netshare;

import android.content.Context;
import android.content.SharedPreferences;

/** Saved settings and the three languages. */
class L {
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("app", Context.MODE_PRIVATE); }

    static String t(Context c, String en, String bn, String hi) {
        int lang = prefs(c).getInt("lang", 1);
        return lang == 0 ? en : lang == 2 ? hi : bn;
    }
}
