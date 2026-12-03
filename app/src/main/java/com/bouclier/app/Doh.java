package com.bouclier.app;

import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** DNS over HTTPS (RFC 8484) : requête DNS binaire envoyée en POST sur le port 443, chiffrée par TLS. */
final class Doh {
    private static final int TIMEOUT_MS = 4000;
    private static final long PAUSE_MS = 30000;
    private static final int MAX_RESPONSE = 65535;
    /** Après un échec (portail Wi-Fi, HTTPS filtré), pause du DNS chiffré pour ne pas ralentir chaque requête. */
    private static volatile long pausedUntil;

    private Doh() { }

    static boolean available() {
        return SystemClock.elapsedRealtime() >= pausedUntil;
    }

    static void resume() {
        pausedUntil = 0;
    }

    /** Réponse DNS binaire, ou null en cas d'échec (le relais bascule alors sur le DNS du réseau). */
    static byte[] query(String url, byte[] dns) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setUseCaches(false);
            c.setRequestProperty("Content-Type", "application/dns-message");
            c.setRequestProperty("Accept", "application/dns-message");
            c.setFixedLengthStreamingMode(dns.length);
            try (OutputStream out = c.getOutputStream()) {
                out.write(dns);
            }
            if (c.getResponseCode() != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + c.getResponseCode());
            ByteArrayOutputStream body = new ByteArrayOutputStream(512);
            try (InputStream in = c.getInputStream()) { // lu en entier puis fermé : connexion réutilisée (keep-alive)
                byte[] buf = new byte[2048];
                int n;
                while ((n = in.read(buf)) > 0) {
                    body.write(buf, 0, n);
                    if (body.size() > MAX_RESPONSE) throw new IOException("réponse trop longue");
                }
            }
            return body.toByteArray();
        } catch (IOException | RuntimeException e) {
            pausedUntil = SystemClock.elapsedRealtime() + PAUSE_MS;
            if (c != null) c.disconnect();
            return null;
        }
    }
}
