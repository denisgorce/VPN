package com.bouclier.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

/** Choix des listes de blocage, mise à jour et serveur DNS. */
public class ListsActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private EditText customUrl;
    private TextView statusView;
    private ProgressBar progress;
    private Button updateBtn;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            refreshStatus();
            if (ListUpdater.isRunning()) handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_lists);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);

        LinearLayout box = findViewById(R.id.sources);
        int pad = Math.round(32 * getResources().getDisplayMetrics().density);
        int gap = Math.round(8 * getResources().getDisplayMetrics().density);
        for (final Sources.Source s : Sources.ALL) {
            CheckBox cb = new CheckBox(this);
            cb.setText(s.name);
            cb.setChecked(Sources.enabled(this, s));
            cb.setOnCheckedChangeListener((button, checked) -> {
                Prefs.setSourceEnabled(this, s.id, checked);
                statusView.setText(R.string.lists_dirty);
            });
            box.addView(cb);
            TextView desc = new TextView(this);
            desc.setText(s.desc);
            desc.setTextAppearance(android.R.style.TextAppearance_Material_Small);
            desc.setPadding(pad, 0, 0, gap);
            box.addView(desc);
        }

        customUrl = findViewById(R.id.custom_url);
        customUrl.setText(Prefs.customUrl(this));
        CheckBox auto = findViewById(R.id.auto_update);
        auto.setChecked(Prefs.autoUpdate(this));
        auto.setOnCheckedChangeListener((button, checked) -> Prefs.setAutoUpdate(this, checked));
        statusView = findViewById(R.id.update_status);
        progress = findViewById(R.id.progress);
        updateBtn = findViewById(R.id.btn_update);
        updateBtn.setOnClickListener(v -> runUpdate());

        CheckBox compat = findViewById(R.id.auto_compat);
        compat.setChecked(Prefs.autoCompat(this));
        compat.setOnCheckedChangeListener((button, checked) -> {
            Prefs.setAutoCompat(this, checked);
            if (FilterVpnService.isRunning()) {
                startService(new Intent(this, FilterVpnService.class).setAction(FilterVpnService.ACTION_RESTART));
            }
        });

        CheckBox pause = findViewById(R.id.auto_pause);
        pause.setChecked(Prefs.autoPause(this));
        pause.setOnCheckedChangeListener((button, checked) -> Prefs.setAutoPause(this, checked));

        RadioGroup group = findViewById(R.id.dns_group);
        String current = Prefs.dns(this);
        for (int i = 0; i < Upstream.VALUES.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setId(View.generateViewId());
            rb.setText(Upstream.LABELS[i]);
            rb.setTag(Upstream.VALUES[i]);
            group.addView(rb);
            if (Upstream.VALUES[i].equals(current)) rb.setChecked(true);
        }
        group.setOnCheckedChangeListener((g, checkedId) -> {
            View rb = g.findViewById(checkedId);
            if (rb != null && rb.getTag() instanceof String) {
                Prefs.setDns(this, (String) rb.getTag());
                Upstream.invalidate();
                Doh.resume();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(poll);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(poll);
        saveCustomUrl();
        super.onPause();
    }

    @Override
    public boolean onNavigateUp() {
        finish();
        return true;
    }

    private void runUpdate() {
        if (!saveCustomUrl()) return;
        ListUpdater.updateAsync(this, null);
        handler.removeCallbacks(poll);
        handler.postDelayed(poll, 200);
        refreshStatus();
    }

    /** Enregistre l'adresse de la liste supplémentaire (https obligatoire). */
    private boolean saveCustomUrl() {
        String url = customUrl.getText().toString().trim();
        if (!url.isEmpty() && !url.startsWith("https://")) {
            customUrl.setError(getString(R.string.custom_url_invalid));
            return false;
        }
        if (!url.equals(Prefs.customUrl(this))) {
            Prefs.setCustomUrl(this, url);
            ListUpdater.cacheFile(this, Sources.CUSTOM_ID).delete();
        }
        return true;
    }

    private void refreshStatus() {
        boolean busy = ListUpdater.isRunning();
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        updateBtn.setEnabled(!busy);
        if (busy) {
            statusView.setText(R.string.lists_updating);
        } else if (statusView.getText().length() == 0 || !getString(R.string.lists_dirty).contentEquals(statusView.getText())) {
            String s = Prefs.lastStatus(this);
            statusView.setText(s.isEmpty() ? getString(R.string.lists_never) : s);
        }
    }
}
