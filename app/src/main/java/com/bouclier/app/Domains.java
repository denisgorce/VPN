package com.bouclier.app;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Règles sur les noms de domaine, sans dépendance Android (testable sur PC). */
final class Domains {
    static final int NONE = 0;
    static final int ALLOW = 1;
    static final int BLOCK = 2;

    private Domains() { }

    /** Saisie utilisateur (URL, *.domaine, majuscules...) vers domaine canonique, ou null si invalide. */
    static String normalize(String input) {
        if (input == null) return null;
        String s = input.trim().toLowerCase(Locale.ROOT);
        int scheme = s.indexOf("://");
        if (scheme >= 0) s = s.substring(scheme + 3);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '/' || c == '?' || c == '#' || c == ':') {
                s = s.substring(0, i);
                break;
            }
        }
        while (s.startsWith("*.")) s = s.substring(2);
        while (s.startsWith(".")) s = s.substring(1);
        while (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return isValid(s) ? s : null;
    }

    /** Nom d'hôte plausible : au moins un point, caractères autorisés, pas une adresse IP. */
    static boolean isValid(String d) {
        int n = d.length();
        if (n < 3 || n > 253 || d.indexOf('.') < 0 || "localhost.localdomain".equals(d)) return false;
        boolean digitsOnly = true;
        char prev = '.';
        for (int i = 0; i < n; i++) {
            char c = d.charAt(i);
            boolean letter = c >= 'a' && c <= 'z';
            boolean digit = c >= '0' && c <= '9';
            if (!letter && !digit && c != '-' && c != '_' && c != '.') return false;
            if (c == '.' && prev == '.') return false;
            if (!digit && c != '.') digitsOnly = false;
            prev = c;
        }
        return prev != '.' && !digitsOnly;
    }

    /** Ajoute les domaines d'une ligne de liste (formats hosts, domaines, *.domaine ou ||domaine^). */
    static void parseLine(String raw, boolean wildcardSource, List<String> exact, List<String> wild) {
        String line = raw;
        int hash = line.indexOf('#');
        if (hash >= 0) line = line.substring(0, hash);
        line = line.trim();
        if (line.isEmpty()) return;
        char first = line.charAt(0);
        if (first == '!' || first == '[') return;
        if (line.startsWith("||")) {
            int end = line.indexOf('^');
            if (end < 0 || end != line.length() - 1) return; // règle adblock avec options : ignorée
            add(line.substring(2, end), true, exact, wild);
            return;
        }
        String[] parts = line.split("\\s+");
        if (parts.length == 1) {
            String d = parts[0];
            boolean w = wildcardSource;
            if (d.startsWith("*.")) {
                d = d.substring(2);
                w = true;
            }
            add(d, w, exact, wild);
        } else {
            for (int i = 1; i < parts.length; i++) add(parts[i], wildcardSource, exact, wild);
        }
    }

    private static void add(String d, boolean wildcard, List<String> exact, List<String> wild) {
        String s = d.toLowerCase(Locale.ROOT);
        while (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        if (isValid(s)) (wildcard ? wild : exact).add(s);
    }

    /** Règles perso : la plus précise l'emporte (sous-domaine avant parent), l'exception avant le blocage. */
    static int userVerdict(Set<String> allow, Set<String> block, String name) {
        if (allow.isEmpty() && block.isEmpty()) return NONE;
        String n = name;
        while (true) {
            if (allow.contains(n)) return ALLOW;
            if (block.contains(n)) return BLOCK;
            int dot = n.indexOf('.');
            if (dot < 0) return NONE;
            n = n.substring(dot + 1);
        }
    }

    /** Vrai si le nom ou l'un de ses domaines parents figure dans le tableau trié. */
    static boolean inSortedWithParents(String[] sorted, String name) {
        if (sorted.length == 0) return false;
        String n = name;
        while (true) {
            if (Arrays.binarySearch(sorted, n) >= 0) return true;
            int dot = n.indexOf('.');
            if (dot < 0) return false;
            n = n.substring(dot + 1);
        }
    }

    /** Domaine parent (pub.exemple.com vers exemple.com), null si trop court (co.uk, com.au...). */
    static String parent(String d) {
        int dot = d.indexOf('.');
        if (dot < 0) return null;
        String p = d.substring(dot + 1);
        int pd = p.indexOf('.');
        if (pd < 0) return null;
        if (pd <= 3 && pd == p.lastIndexOf('.')) return null;
        return p;
    }
}
