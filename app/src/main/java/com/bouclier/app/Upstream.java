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

/** Résolveur des requêtes autorisées : DNS chiffré (HTTPS, port 443) ou DNS du réseau (port 53). */
final class Upstream {
    static final String SYSTEM = "reseau";
    static final String DOH_CLOUDFLARE = "doh_cloudflare";
    static final String DOH_GOOGLE = "doh_google";
    static final String DOH_QUAD9 = "doh_quad9";
    static final String[] VALUES = { DOH_CLOUDFLARE, DOH_GOOGLE, DOH_QUAD9, SYSTEM };
    static final int[] LABELS = { R.string.dns_doh_cloudflare, R.string.dns_doh_google, R.string.dns_doh_quad9, R.string.dns_system };
    private static final String FALLBACK = "1.1.1.1";
    private static final long CACHE_MS = 10000;

    private static volatile InetAddress cached;
    private static volatile long cachedAt;

    private Upstream() { }

    /** Adresse DNS-over-HTTPS (IP littérale : aucune résolution préalable), null si mode DNS du réseau. */
    static String dohUrl(Context c) {
        String v = Prefs.dns(c);
        if (DOH_CLOUDFLARE.equals(v)) return "https://1.1.1.1/dns-query";
        if (DOH_GOOGLE.equals(v)) return "https://8.8.8.8/dns-query";
        if (DOH_QUAD9.equals(v)) return "https://9.9.9.9/dns-query";
        return null;
    }

    /** Serveur DNS classique (UDP 53) : celui du réseau réel, ou secours si le DNS chiffré échoue. */
    static InetAddress udpServer(Context c) {
        String v = Prefs.dns(c);
        if (!v.startsWith("doh_") && !SYSTEM.equals(v)) return literal(v); // ancien réglage (IP)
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
