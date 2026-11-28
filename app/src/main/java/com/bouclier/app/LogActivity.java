package com.bouclier.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Dernières requêtes DNS, avec autorisation ou blocage d'un domaine d'un appui. */
public class LogActivity extends Activity {
    private final List<QueryLog.Entry> items = new ArrayList<>();
    private final SimpleDateFormat time = new SimpleDateFormat("HH:mm:ss", Locale.FRANCE);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ListView list;
    private CheckBox onlyBlocked;
    private BaseAdapter adapter;
    private ColorStateList secondary;
    private ColorStateList red;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (list.getFirstVisiblePosition() == 0) refresh(); // pas de saut pendant le défilement
            handler.postDelayed(this, 2000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_log);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        TypedArray a = obtainStyledAttributes(new int[] { android.R.attr.textColorSecondary });
        secondary = a.getColorStateList(0);
        a.recycle();
        red = ColorStateList.valueOf(getColor(R.color.blocked));

        list = findViewById(R.id.list);
        onlyBlocked = findViewById(R.id.only_blocked);
        list.setEmptyView(findViewById(R.id.empty));
        adapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return items.size();
            }

            @Override
            public QueryLog.Entry getItem(int position) {
                return items.get(position);
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View v = convertView != null ? convertView
                        : getLayoutInflater().inflate(R.layout.item_log, parent, false);
                QueryLog.Entry e = items.get(position);
                TextView domain = v.findViewById(R.id.domain);
                TextView meta = v.findViewById(R.id.meta);
                domain.setText(e.domain);
                meta.setText(getString(e.blocked ? R.string.log_blocked : R.string.log_allowed, time.format(new Date(e.time))));
                if (e.blocked || secondary != null) meta.setTextColor(e.blocked ? red : secondary);
                return v;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> showActions(items.get(position)));
        onlyBlocked.setOnCheckedChangeListener((button, checked) -> refresh());
        findViewById(R.id.btn_clear).setOnClickListener(v -> {
            QueryLog.clear();
            refresh();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        handler.postDelayed(tick, 2000);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(tick);
        super.onPause();
    }

    @Override
    public boolean onNavigateUp() {
        finish();
        return true;
    }

    private void refresh() {
        items.clear();
        items.addAll(QueryLog.snapshot(onlyBlocked.isChecked()));
        adapter.notifyDataSetChanged();
    }

    private void showActions(QueryLog.Entry e) {
        final String d = e.domain;
        final String parent = Domains.parent(d);
        final List<CharSequence> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();
        if (e.blocked) {
            labels.add(getString(R.string.action_allow, d));
            actions.add(() -> setRule(d, true));
            if (parent != null) {
                labels.add(getString(R.string.action_allow_parent, parent));
                actions.add(() -> setRule(parent, true));
            }
        } else {
            labels.add(getString(R.string.action_block, d));
            actions.add(() -> setRule(d, false));
            if (parent != null) {
                labels.add(getString(R.string.action_block_parent, parent));
                actions.add(() -> setRule(parent, false));
            }
        }
        labels.add(getString(R.string.action_copy));
        actions.add(() -> copy(d));
        new AlertDialog.Builder(this)
                .setTitle(d)
                .setItems(labels.toArray(new CharSequence[0]), (dialog, which) -> actions.get(which).run())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** allow = exception (jamais bloqué) ; sinon blocage perso. La règle opposée sur le même domaine est retirée. */
    private void setRule(String domain, boolean allow) {
        Prefs.removeRule(this, allow ? Prefs.RULES_BLOCK : Prefs.RULES_ALLOW, domain);
        Prefs.addRule(this, allow ? Prefs.RULES_ALLOW : Prefs.RULES_BLOCK, domain);
        Blocklist.reloadUserRules(this);
        Toast.makeText(this, getString(allow ? R.string.toast_allowed : R.string.toast_blocked, domain),
                Toast.LENGTH_SHORT).show();
    }

    private void copy(String domain) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("domaine", domain));
        Toast.makeText(this, R.string.toast_copied, Toast.LENGTH_SHORT).show();
    }
}
