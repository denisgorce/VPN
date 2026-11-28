package com.bouclier.app;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.SystemClock;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;

/** Serveur DNS qui reçoit les requêtes autorisées. */
final class Upstream {
    static final String SYSTEM = "reseau";
    static final String[] VALUES = { SYSTEM, "1.1.1.1", "9.9.9.9", "8.8.8.8" };
    static final int[] LABELS = { R.string.dns_system, R.string.dns_cloudflare, R.string.dns_quad9, R.string.dns_google };
    private static final String FALLBACK = "1.1.1.1";
    private static final long CACHE_MS = 10000;

    private static volatile InetAddress cached;
    private static volatile long cachedAt;

    private Upstream() { }

    static InetAddress get(Context c) {
        String v = Prefs.dns(c);
        if (!SYSTEM.equals(v)) return literal(v);
        InetAddress a = cached;
        long now = SystemClock.elapsedRealtime();
        if (a != null && now - cachedAt < CACHE_MS) return a;
        a = fromNetwork(c);
        if (a == null) a = literal(FALLBACK);
        cached = a;
        cachedAt = now;
        return a;
    }

    static void invalidate() {
        cached = null;
    }

    /** DNS du réseau réel (Wi-Fi ou mobile). L'appli est exclue du VPN : son réseau actif est le réseau réel. */
    private static InetAddress fromNetwork(Context c) {
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return null;
        Network n = cm.getActiveNetwork();
        NetworkCapabilities caps = n != null ? cm.getNetworkCapabilities(n) : null;
        if (caps == null || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            n = null;
            for (Network m : cm.getAllNetworks()) {
                NetworkCapabilities mc = cm.getNetworkCapabilities(m);
                if (mc != null && !mc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                        && mc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    n = m;
                    break;
                }
            }
            if (n == null) return null;
        }
        LinkProperties lp = cm.getLinkProperties(n);
        if (lp == null) return null;
        InetAddress v6 = null;
        for (InetAddress a : lp.getDnsServers()) {
            if (FilterVpnService.VPN_DNS.equals(a.getHostAddress())) continue;
            if (a instanceof Inet4Address) return a;
            if (v6 == null) v6 = a;
        }
        return v6;
    }

    private static InetAddress literal(String ip) {
        try {
            return InetAddress.getByName(ip); // adresse IP littérale : aucune résolution réseau
        } catch (UnknownHostException e) {
            return null;
        }
    }
}
