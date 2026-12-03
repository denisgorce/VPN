package com.bouclier.app;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/** Listes de blocage proposées. wildcard = une entrée bloque aussi ses sous-domaines. */
final class Sources {
    static final String BASE_ASSET = "base.txt";
    static final String ASSET_PREFIX = "asset:";
    static final String CUSTOM_ID = "perso";
    private static final String GH = "https://raw.githubusercontent.com/";

    static final class Source {
        final String id;
        final int name;
        final int desc;
        final String url;
        final boolean wildcard;
        final boolean defaultOn;

        Source(String id, int name, int desc, String url, boolean wildcard, boolean defaultOn) {
            this.id = id;
            this.name = name;
            this.desc = desc;
            this.url = url;
            this.wildcard = wildcard;
            this.defaultOn = defaultOn;
        }
    }

    static final Source[] ALL = {
            new Source("base", R.string.src_base, R.string.src_base_desc,
                    ASSET_PREFIX + BASE_ASSET, true, true),
            new Source("hagezi_light", R.string.src_hz_light, R.string.src_hz_light_desc,
                    GH + "hagezi/dns-blocklists/main/wildcard/light-onlydomains.txt", true, true),
            new Source("hagezi_normal", R.string.src_hz_normal, R.string.src_hz_normal_desc,
                    GH + "hagezi/dns-blocklists/main/wildcard/multi-onlydomains.txt", true, false),
            new Source("hagezi_pro", R.string.src_hz_pro, R.string.src_hz_pro_desc,
                    GH + "hagezi/dns-blocklists/main/wildcard/pro-onlydomains.txt", true, false),
            new Source("stevenblack", R.string.src_sb, R.string.src_sb_desc,
                    GH + "StevenBlack/hosts/master/hosts", false, false),
            new Source("adaway", R.string.src_adaway, R.string.src_adaway_desc,
                    GH + "AdAway/adaway.github.io/master/hosts.txt", false, false),
    };

    private Sources() { }

    static boolean enabled(Context c, Source s) {
        return Prefs.sourceEnabled(c, s.id, s.defaultOn);
    }

    /** Sources cochées, plus la liste supplémentaire si une adresse https est renseignée. */
    static List<Source> active(Context c) {
        List<Source> out = new ArrayList<>();
        for (Source s : ALL) {
            if (enabled(c, s)) out.add(s);
        }
        String custom = Prefs.customUrl(c);
        if (custom.startsWith("https://")) {
            out.add(new Source(CUSTOM_ID, R.string.src_custom, R.string.src_custom, custom, false, true));
        }
        return out;
    }
}
