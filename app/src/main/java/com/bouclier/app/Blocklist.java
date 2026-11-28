package com.bouclier.app;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** Domaines bloqués en mémoire : listes téléchargées (tableaux triés) et règles personnelles. */
final class Blocklist {
    static final String EXACT_FILE = "exact.txt";
    static final String WILD_FILE = "wildcard.txt";

    private static volatile String[] exact = new String[0];   // format hosts : nom exact
    private static volatile String[] wild = new String[0];    // sous-domaines inclus
    private static volatile Set<String> userBlock = Collections.emptySet();
    private static volatile Set<String> userAllow = Collections.emptySet();
    private static volatile boolean loaded;
    private static final AtomicBoolean loading = new AtomicBoolean();

    private Blocklist() { }

    static boolean isBlocked(String name) {
        int v = Domains.userVerdict(userAllow, userBlock, name);
        if (v != Domains.NONE) return v == Domains.BLOCK;
        return Arrays.binarySearch(exact, name) >= 0 || Domains.inSortedWithParents(wild, name);
    }

    static int size() {
        return exact.length + wild.length;
    }

    static boolean isLoaded() {
        return loaded;
    }

    /** Charge les listes en tâche de fond si ce n'est pas déjà fait. */
    static void ensureLoaded(Context ctx) {
        if (loaded || !loading.compareAndSet(false, true)) return;
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            try {
                load(app);
            } finally {
                loading.set(false);
            }
        }, "bouclier-chargement").start();
    }

    private static synchronized void load(Context ctx) {
        reloadUserRules(ctx);
        File dir = dir(ctx);
        File fe = new File(dir, EXACT_FILE);
        File fw = new File(dir, WILD_FILE);
        try {
            String[] e = fe.exists() ? readSorted(new FileInputStream(fe)) : new String[0];
            String[] w = fw.exists() ? readSorted(new FileInputStream(fw)) : readBase(ctx);
            exact = e;
            wild = w;
        } catch (IOException ex) {
            Log.w("Bouclier", "Lecture des listes impossible", ex);
            try {
                if (wild.length == 0) wild = readBase(ctx);
            } catch (IOException ignored) {
            }
        }
        loaded = true;
    }

    static void reloadUserRules(Context ctx) {
        userBlock = Prefs.rules(ctx, Prefs.RULES_BLOCK);
        userAllow = Prefs.rules(ctx, Prefs.RULES_ALLOW);
    }

    /** Remplace les listes en mémoire après une mise à jour. */
    static synchronized void replace(String[] e, String[] w) {
        exact = e;
        wild = w;
        loaded = true;
    }

    static File dir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "listes");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    private static String[] readBase(Context ctx) throws IOException {
        List<String> e = new ArrayList<>();
        List<String> w = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                ctx.getAssets().open(Sources.BASE_ASSET), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) Domains.parseLine(line, true, e, w);
        }
        w.addAll(e);
        return sortedUnique(w);
    }

    private static String[] readSorted(InputStream in) throws IOException {
        ArrayList<String> list = new ArrayList<>(100000);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8), 65536)) {
            String line;
            while ((line = r.readLine()) != null) {
                if (!line.isEmpty()) list.add(line);
            }
        }
        String[] a = list.toArray(new String[0]);
        for (int i = 1; i < a.length; i++) {
            if (a[i - 1].compareTo(a[i]) > 0) {
                Arrays.sort(a);
                break;
            }
        }
        return a;
    }

    static String[] sortedUnique(List<String> list) {
        Collections.sort(list);
        ArrayList<String> out = new ArrayList<>(list.size());
        String prev = null;
        for (String s : list) {
            if (!s.equals(prev)) out.add(s);
            prev = s;
        }
        return out.toArray(new String[0]);
    }
}
