package com.bouclier.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Domaines bloqués perso ou exceptions (sous-domaines compris). */
public class RulesActivity extends Activity {
    static final String EXTRA_KEY = "cle";

    private final List<String> items = new ArrayList<>();
    private String key;
    private ArrayAdapter<String> adapter;
    private EditText input;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_rules);
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);
        key = Prefs.RULES_ALLOW.equals(getIntent().getStringExtra(EXTRA_KEY)) ? Prefs.RULES_ALLOW : Prefs.RULES_BLOCK;
        boolean allow = Prefs.RULES_ALLOW.equals(key);
        setTitle(allow ? R.string.rules_allow_title : R.string.rules_block_title);
        ((TextView) findViewById(R.id.rules_hint)).setText(allow ? R.string.rules_allow_hint : R.string.rules_block_hint);

        input = findViewById(R.id.input);
        ListView list = findViewById(R.id.list);
        list.setEmptyView(findViewById(R.id.empty));
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, items);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> confirmRemove(items.get(position)));
        findViewById(R.id.btn_add).setOnClickListener(v -> add());
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            add();
            return true;
        });
        refresh();
    }

    @Override
    public boolean onNavigateUp() {
        finish();
        return true;
    }

    private void add() {
        String d = Domains.normalize(input.getText().toString());
        if (d == null) {
            input.setError(getString(R.string.invalid_domain));
            return;
        }
        Prefs.removeRule(this, Prefs.RULES_ALLOW.equals(key) ? Prefs.RULES_BLOCK : Prefs.RULES_ALLOW, d);
        Prefs.addRule(this, key, d);
        Blocklist.reloadUserRules(this);
        input.setText("");
        refresh();
    }

    private void confirmRemove(final String d) {
        new AlertDialog.Builder(this)
                .setTitle(d)
                .setMessage(R.string.rules_remove_confirm)
                .setPositiveButton(R.string.remove, (dialog, which) -> {
                    Prefs.removeRule(this, key, d);
                    Blocklist.reloadUserRules(this);
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void refresh() {
        items.clear();
        items.addAll(Prefs.rules(this, key));
        Collections.sort(items);
        adapter.notifyDataSetChanged();
    }
}
