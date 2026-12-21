package com.bouclier.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.NumberFormat;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Réglages enregistrés sur le téléphone (aucune donnée envoyée ailleurs). */
final class Prefs {
    static final String RULES_BLOCK = "regles_bloquees";
    static final String RULES_ALLOW = "regles_autorisees";
    private static final String FILE = "bouclier";

    private Prefs() { }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) { return sp(c).getBoolean("actif", false); }

    static void setEnabled(Context c, boolean v) { sp(c).edit().putBoolean("actif", v).apply(); }

    static String dns(Context c) { return sp(c).getString("dns", Upstream.DOH_CLOUDFLARE); }

    static void setDns(Context c, String v) { sp(c).edit().putString("dns", v).apply(); }

    static boolean sourceEnabled(Context c, String id, boolean def) { return sp(c).getBoolean("src_" + id, def); }

    static void setSourceEnabled(Context c, String id, boolean v) { sp(c).edit().putBoolean("src_" + id, v).apply(); }

    static String customUrl(Context c) { return sp(c).getString("url_perso", ""); }

    static void setCustomUrl(Context c, String v) { sp(c).edit().putString("url_perso", v).apply(); }

    static boolean autoUpdate(Context c) { return sp(c).getBoolean("maj_auto", true); }

    static void setAutoUpdate(Context c, boolean v) { sp(c).edit().putBoolean("maj_auto", v).apply(); }

    static long lastUpdate(Context c) { return sp(c).getLong("maj_date", 0); }

    static void setLastUpdate(Context c, long t) { sp(c).edit().putLong("maj_date", t).apply(); }

    static String lastStatus(Context c) { return sp(c).getString("maj_statut", ""); }

    static void setLastStatus(Context c, String s) { sp(c).edit().putString("maj_statut", s).apply(); }

    static boolean autoCompat(Context c) { return sp(c).getBoolean("compat_auto", true); }

    static void setAutoCompat(Context c, boolean v) { sp(c).edit().putBoolean("compat_auto", v).apply(); }

    static boolean autoPause(Context c) { return sp(c).getBoolean("pause_auto", true); }

    static void setAutoPause(Context c, boolean v) { sp(c).edit().putBoolean("pause_auto", v).apply(); }

    static boolean welcomeShown(Context c) { return sp(c).getBoolean("accueil_vu", false); }

    static void setWelcomeShown(Context c) { sp(c).edit().putBoolean("accueil_vu", true).apply(); }

    static boolean notifAsked(Context c) { return sp(c).getBoolean("notif_demandee", false); }

    static void setNotifAsked(Context c) { sp(c).edit().putBoolean("notif_demandee", true).apply(); }

    /** Copie modifiable des règles perso (bloquées ou autorisées). */
    static Set<String> rules(Context c, String key) {
        return new HashSet<>(sp(c).getStringSet(key, Collections.<String>emptySet()));
    }

    static void addRule(Context c, String key, String domain) {
        Set<String> s = rules(c, key);
        s.add(domain);
        sp(c).edit().putStringSet(key, s).apply();
    }

    static void removeRule(Context c, String key, String domain) {
        Set<String> s = rules(c, key);
        if (s.remove(domain)) sp(c).edit().putStringSet(key, s).apply();
    }

    static String formatCount(long n) {
        return NumberFormat.getIntegerInstance(Locale.FRANCE).format(n);
    }
}
