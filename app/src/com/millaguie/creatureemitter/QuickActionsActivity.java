package com.millaguie.creatureemitter;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Settings screen for choosing the home-screen quick actions. */
public class QuickActionsActivity extends Activity {
    private final List<CheckBox> boxes = new ArrayList<>();
    private final List<String> keys = new ArrayList<>();
    private boolean updating = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#FAFAFA"));
        scroll.setClipToPadding(false);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(14), dp(16), dp(20));
        scroll.addView(root, new ScrollView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        UiChrome.addHeader(this, root, I18n.s("Accesos rápidos"),
            I18n.s("Elige hasta ") + QuickActions.MAX_ACTIONS + I18n.s(" acciones para la pantalla de inicio"));

        List<String> selected = QuickActions.load(this);
        keys.addAll(QuickActions.allKeys());
        for (String key : keys) {
            CheckBox cb = new CheckBox(this);
            cb.setText(QuickActions.label(this, key) + "\n" + QuickActions.description(this, key));
            cb.setTextSize(14);
            cb.setTextColor(Color.parseColor("#222222"));
            cb.setPadding(dp(4), dp(8), dp(4), dp(8));
            cb.setChecked(selected.contains(key));
            cb.setTag(key);
            cb.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                    if (updating) return;
                    if (isChecked && selectedCount() > QuickActions.MAX_ACTIONS) {
                        updating = true;
                        buttonView.setChecked(false);
                        updating = false;
                        Toast.makeText(QuickActionsActivity.this,
                            I18n.s("Máximo ") + QuickActions.MAX_ACTIONS + I18n.s(" accesos rápidos"),
                            Toast.LENGTH_SHORT).show();
                        return;
                    }
                    saveCurrent();
                }
            });
            boxes.add(cb);
            root.addView(cb, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        Button reset = new Button(this);
        reset.setText(I18n.s("Restablecer (solo Escanear tarjeta NFC)"));
        reset.setAllCaps(false);
        reset.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                updating = true;
                for (CheckBox cb : boxes) cb.setChecked(false);
                updating = false;
                for (CheckBox cb : boxes) {
                    if (QuickActions.DEFAULT_ACTION.equals(cb.getTag())) {
                        updating = true;
                        cb.setChecked(true);
                        updating = false;
                    }
                }
                saveCurrent();
            }
        });
        LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        resetLp.setMargins(0, dp(12), 0, 0);
        root.addView(reset, resetLp);

        TextView note = new TextView(this);
        note.setText(I18n.s("Los cambios se guardan automáticamente y se aplican al volver a Inicio."));
        note.setTextSize(12);
        note.setTextColor(Color.parseColor("#666666"));
        note.setPadding(0, dp(10), 0, 0);
        root.addView(note);

        UiInsets.apply(scroll);
        setContentView(scroll);
    }

    private int selectedCount() {
        int count = 0;
        for (CheckBox cb : boxes) if (cb.isChecked()) count++;
        return count;
    }

    private void saveCurrent() {
        List<String> selected = new ArrayList<>();
        for (CheckBox cb : boxes) {
            if (cb.isChecked() && cb.getTag() instanceof String) {
                selected.add((String) cb.getTag());
            }
        }
        QuickActions.save(this, selected);
    }

    private int dp(int value) {
        return UiChrome.dp(this, value);
    }
}
