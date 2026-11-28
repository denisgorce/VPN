package com.bouclier.app;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/** Compteurs et dernières requêtes, en mémoire uniquement (rien n'est écrit sur le disque). */
final class QueryLog {
    static final class Entry {
        final long time;
        final String domain;
        final boolean blocked;

        Entry(long time, String domain, boolean blocked) {
            this.time = time;
            this.domain = domain;
            this.blocked = blocked;
        }
    }

    private static final int MAX = 300;
    private static final ArrayDeque<Entry> entries = new ArrayDeque<>();
    private static final AtomicLong total = new AtomicLong();
    private static final AtomicLong blocked = new AtomicLong();

    private QueryLog() { }

    static void record(String domain, boolean isBlocked) {
        total.incrementAndGet();
        if (isBlocked) blocked.incrementAndGet();
        long now = System.currentTimeMillis();
        synchronized (entries) {
            Entry last = entries.peekFirst();
            // Requêtes A + AAAA du même nom : une seule ligne
            if (last != null && last.blocked == isBlocked && last.domain.equals(domain) && now - last.time < 2000) return;
            entries.addFirst(new Entry(now, domain, isBlocked));
            while (entries.size() > MAX) entries.removeLast();
        }
    }

    /** Copie du journal, plus récent en premier. */
    static List<Entry> snapshot(boolean blockedOnly) {
        synchronized (entries) {
            List<Entry> out = new ArrayList<>(entries.size());
            for (Entry e : entries) {
                if (!blockedOnly || e.blocked) out.add(e);
            }
            return out;
        }
    }

    static void clear() {
        synchronized (entries) {
            entries.clear();
        }
    }

    static void resetCounters() {
        total.set(0);
        blocked.set(0);
    }

    static long total() { return total.get(); }

    static long blocked() { return blocked.get(); }
}
