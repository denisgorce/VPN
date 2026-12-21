package com.bouclier.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Date;

public class MainActivity extends Activity {
    private static final int REQ_VPN = 10;
    private static final int REQ_NOTIF = 11;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Button toggle;
    private TextView status;
    private TextView stats;
    private TextView listInfo;
    private Integer shownState;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        toggle = findViewById(R.id.toggle);
        status = findViewById(R.id.status);
        stats = findViewById(R.id.stats);
        listInfo = findViewById(R.id.list_info);

        toggle.setOnClickListener(v -> {
            if (FilterVpnService.isRunning() || FilterVpnService.isPaused()) stopFilter();
            else startFilter();
        });
        findViewById(R.id.btn_log).setOnClickListener(v -> startActivity(new Intent(this, LogActivity.class)));
        findViewById(R.id.btn_block).setOnClickListener(v -> openRules(Prefs.RULES_BLOCK));
        findViewById(R.id.btn_allow).setOnClickListener(v -> openRules(Prefs.RULES_ALLOW));
        findViewById(R.id.btn_lists).setOnClickListener(v -> startActivity(new Intent(this, ListsActivity.class)));
        findViewById(R.id.btn_help).setOnClickListener(v -> showHelp());

        Blocklist.ensureLoaded(this);
        if (!Prefs.welcomeShown(this)) showWelcome();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(tick);
        super.onPause();
    }

    private void startFilter() {
        // Android 13+ : la notification (compteur + bouton Désactiver) demande une autorisation, une seule fois
        if (Build.VERSION.SDK_INT >= 33 && !Prefs.notifAsked(this)
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            Prefs.setNotifAsked(this);
            requestPermissions(new String[] { Manifest.permission.POST_NOTIFICATIONS }, REQ_NOTIF);
            return;
        }
        prepareVpn();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_NOTIF) prepareVpn();
    }

    private void prepareVpn() {
        Intent consent;
        try {
            consent = VpnService.prepare(this);
        } catch (Exception e) {
            toast(getString(R.string.vpn_unavailable));
            return;
        }
        if (consent == null) {
            launchService();
            return;
        }
        try {
            startActivityForResult(consent, REQ_VPN);
        } catch (ActivityNotFoundException e) {
            toast(getString(R.string.vpn_unavailable));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_VPN) return;
        if (resultCode == RESULT_OK) launchService();
        else toast(getString(R.string.vpn_refused));
    }

    private void launchService() {
        Prefs.setEnabled(this, true);
        startService(new Intent(this, FilterVpnService.class).setAction(FilterVpnService.ACTION_START));
    }

    private void stopFilter() {
        Prefs.setEnabled(this, false);
        startService(new Intent(this, FilterVpnService.class).setAction(FilterVpnService.ACTION_STOP));
    }

    private void openRules(String key) {
        startActivity(new Intent(this, RulesActivity.class).putExtra(RulesActivity.EXTRA_KEY, key));
    }

    private void refresh() {
        boolean on = FilterVpnService.isRunning() || FilterVpnService.isPaused();
        int state = FilterVpnService.isPaused() ? 2 : on ? 1 : 0;
        if (shownState == null || shownState != state) {
            shownState = state;
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(getColor(on ? R.color.on : R.color.off));
            toggle.setBackground(bg);
            toggle.setText(on ? R.string.toggle_on : R.string.toggle_off);
            status.setText(state == 2 ? R.string.status_paused : on ? R.string.status_on : R.string.status_off);
        }
        long total = QueryLog.total();
        long blocked = QueryLog.blocked();
        if (total > 0) {
            int pct = (int) Math.round(blocked * 100.0 / total);
            stats.setText(getString(R.string.stats_fmt, Prefs.formatCount(total), Prefs.formatCount(blocked), pct));
        } else {
            stats.setText(on ? R.string.stats_waiting : R.string.stats_none);
        }
        listInfo.setText(listSummary());
    }

    private String listSummary() {
        if (ListUpdater.isRunning()) return getString(R.string.lists_updating);
        String count = Prefs.formatCount(Blocklist.size());
        long last = Prefs.lastUpdate(this);
        if (last == 0) return getString(R.string.lists_base_only, count);
        return getString(R.string.lists_fmt, count, DateFormat.getDateFormat(this).format(new Date(last)));
    }

    private void showWelcome() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.welcome_title)
                .setMessage(R.string.welcome_text)
                .setCancelable(false)
                .setPositiveButton(R.string.welcome_download, (d, w) -> {
                    Prefs.setWelcomeShown(this);
                    toast(getString(R.string.update_started));
                    ListUpdater.updateAsync(this, (ok, msg) -> {
                        if (!isDestroyed()) toast(msg);
                    });
                })
                .setNegativeButton(R.string.later, (d, w) -> Prefs.setWelcomeShown(this))
                .show();
    }

    private void showHelp() {
        String version = "";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.help_title)
                .setMessage(getString(R.string.help_text) + "\n\n" + getString(R.string.version_fmt, version))
                .setPositiveButton(android.R.string.ok, null)
                .setNeutralButton(R.string.open_vpn_settings, (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_VPN_SETTINGS));
                    } catch (ActivityNotFoundException e) {
                        toast(getString(R.string.settings_unavailable));
                    }
                })
                .show();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }
}
