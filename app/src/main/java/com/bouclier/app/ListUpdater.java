package com.bouclier.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** Téléchargement, fusion et enregistrement des listes de blocage. */
final class ListUpdater {
    interface Callback {
        void onDone(boolean ok, String message);
    }

    private static final long WEEK_MS = 7L * 24 * 3600 * 1000;
    private static final long MAX_BYTES = 60L * 1024 * 1024;
    private static final int MAX_LINES = 3_000_000;
    private static final AtomicBoolean running = new AtomicBoolean();

    private ListUpdater() { }

    static boolean isRunning() {
        return running.get();
    }

    static void updateAsync(Context ctx, final Callback cb) {
        final Context app = ctx.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        if (!running.compareAndSet(false, true)) {
            if (cb != null) main.post(() -> cb.onDone(false, app.getString(R.string.update_busy)));
            return;
        }
        new Thread(() -> {
            boolean ok;
            String msg;
            try {
                msg = update(app);
                ok = true;
            } catch (Exception e) {
                msg = app.getString(R.string.update_failed, String.valueOf(e.getMessage()));
                ok = false;
            }
            Prefs.setLastStatus(app, msg);
            running.set(false);
            final boolean fOk = ok;
            final String fMsg = msg;
            if (cb != null) main.post(() -> cb.onDone(fOk, fMsg));
        }, "bouclier-maj").start();
    }

    /** Mise à jour hebdomadaire, seulement si activée et si les listes ont déjà été téléchargées une fois. */
    static void updateIfStale(Context ctx) {
        long last = Prefs.lastUpdate(ctx);
        if (Prefs.autoUpdate(ctx) && last > 0 && System.currentTimeMillis() - last > WEEK_MS && !running.get()) {
            updateAsync(ctx, null);
        }
    }

    private static String update(Context ctx) throws IOException {
        List<String> exact = new ArrayList<>();
        List<String> wild = new ArrayList<>();
        int done = 0;
        int cached = 0;
        int failed = 0;
        StringBuilder errors = new StringBuilder();
        for (Sources.Source s : Sources.active(ctx)) {
            boolean[] fromCache = new boolean[1];
            try (BufferedReader r = open(ctx, s, fromCache)) {
                String line;
                int n = 0;
                while ((line = r.readLine()) != null && n++ < MAX_LINES) {
                    Domains.parseLine(line, s.wildcard, exact, wild);
                }
                done++;
                if (fromCache[0]) cached++;
            } catch (IOException e) {
                failed++;
                errors.append('\n').append(ctx.getString(s.name)).append(" : ").append(e.getMessage());
            }
        }
        if (done == 0 && failed > 0) throw new IOException(ctx.getString(R.string.update_none) + errors);
        String[] e = Blocklist.sortedUnique(exact);
        String[] w = Blocklist.sortedUnique(wild);
        File dir = Blocklist.dir(ctx);
        write(new File(dir, Blocklist.EXACT_FILE), e);
        write(new File(dir, Blocklist.WILD_FILE), w);
        Blocklist.replace(e, w);
        long now = System.currentTimeMillis();
        Prefs.setLastUpdate(ctx, now);
        String when = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.FRANCE).format(new Date(now));
        StringBuilder msg = new StringBuilder(ctx.getString(R.string.update_ok, Prefs.formatCount(e.length + w.length), done, when));
        if (cached > 0) msg.append(ctx.getString(R.string.update_cache, cached));
        if (failed > 0) msg.append(ctx.getString(R.string.update_partial, failed)).append(errors);
        return msg.toString();
    }

    /** Ouvre une source : fichier intégré, ou téléchargement (copie précédente si le réseau échoue). */
    private static BufferedReader open(Context ctx, Sources.Source s, boolean[] fromCache) throws IOException {
        InputStream in;
        if (s.url.startsWith(Sources.ASSET_PREFIX)) {
            in = ctx.getAssets().open(s.url.substring(Sources.ASSET_PREFIX.length()));
        } else {
            File cache = cacheFile(ctx, s.id);
            try {
                download(s.url, cache);
            } catch (IOException e) {
                if (!cache.exists()) throw e;
                fromCache[0] = true;
            }
            in = new FileInputStream(cache);
        }
        return new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8), 65536);
    }

    static File cacheFile(Context ctx, String id) {
        return new File(Blocklist.dir(ctx), "src_" + id + ".txt");
    }

    private static void download(String url, File dest) throws IOException {
        File tmp = new File(dest.getPath() + ".part");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", "Bouclier-Android");
        try {
            int code = c.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + code);
            long total = 0;
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_BYTES) throw new IOException("fichier trop volumineux");
                    out.write(buf, 0, n);
                }
            }
            if (!tmp.renameTo(dest)) throw new IOException("écriture impossible");
        } catch (IOException e) {
            tmp.delete();
            throw e;
        } finally {
            c.disconnect();
        }
    }

    private static void write(File f, String[] items) throws IOException {
        File tmp = new File(f.getPath() + ".part");
        try (Writer w = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8), 65536)) {
            for (String s : items) {
                w.write(s);
                w.write('\n');
            }
        }
        if (!tmp.renameTo(f)) throw new IOException("écriture impossible : " + f.getName());
    }
}
