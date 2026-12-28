package com.millaguie.creatureemitter;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Screen 2: local vault and import/edit actions. */
public class VaultActivity extends Activity {
    private AppState state;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private CreatureAdapter adapter;

    private TextView summaryText;
    private TextView selectedName;
    private TextView selectedMeta;
    private TextView emptyText;
    private ImageView spriteView;
    private CheckBox localOnlyCheck;
    private CheckBox signedOnlyCheck;
    private EditText searchEdit;
    private ListView listView;
    private Button importCurrentBtn;
    private Button importAllBtn;
    private Button editBtn;

    private boolean updatingUi = false;
    private boolean showLocalOnly = true;
    private boolean showSignedOnly = false;

    private final Runnable stateListener = new Runnable() {
        @Override public void run() {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    if (!isFinishing() && !isDestroyed()) refreshUi();
                }
            });
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        state = AppState.get();
        setContentView(buildUi());
        adapter = new CreatureAdapter(this);
        listView.setAdapter(adapter);
        state.addListener(stateListener);
        refreshUi();
        state.ensureLoadedAsync(getApplicationContext(), new Runnable() {
            @Override public void run() {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (!isFinishing() && !isDestroyed()) {
                            refreshUi();
                        }
                    }
                });
            }
        });
    }

    private View buildUi() {
        LinearLayout root = UiChrome.root(this);
        UiChrome.addHeader(this, root, I18n.s("Almacén local"),
            I18n.s("Criaturas guardadas en la app; importa desde backups o edita y crea nuevas"));

        summaryText = new TextView(this);
        summaryText.setTextSize(13);
        summaryText.setTextColor(Color.parseColor("#444444"));
        summaryText.setPadding(0, 0, 0, dp(6));
        root.addView(summaryText);

        LinearLayout filters = new LinearLayout(this);
        filters.setOrientation(LinearLayout.HORIZONTAL);
        localOnlyCheck = new CheckBox(this);
        localOnlyCheck.setTextSize(12);
        localOnlyCheck.setTextColor(Color.parseColor("#222222"));
        localOnlyCheck.setChecked(true);
        localOnlyCheck.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                if (!updatingUi) {
                    showLocalOnly = isChecked;
                    refreshList();
                }
            }
        });
        filters.addView(localOnlyCheck, new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        signedOnlyCheck = new CheckBox(this);
        signedOnlyCheck.setTextSize(12);
        signedOnlyCheck.setTextColor(Color.parseColor("#222222"));
        signedOnlyCheck.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                if (!updatingUi) {
                    showSignedOnly = isChecked;
                    refreshList();
                }
            }
        });
        filters.addView(signedOnlyCheck, new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(filters);

        LinearLayout selectedRow = new LinearLayout(this);
        selectedRow.setOrientation(LinearLayout.HORIZONTAL);
        selectedRow.setGravity(Gravity.CENTER_VERTICAL);
        selectedRow.setPadding(dp(8), dp(6), dp(8), dp(6));
        selectedRow.setBackgroundColor(Color.parseColor("#EEF2F7"));
        spriteView = new ImageView(this);
        int imgSize = dp(52);
        LinearLayout.LayoutParams imgLp = new LinearLayout.LayoutParams(imgSize, imgSize);
        imgLp.setMargins(0, 0, dp(10), 0);
        spriteView.setLayoutParams(imgLp);
        spriteView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        spriteView.setBackgroundColor(Color.WHITE);
        selectedRow.addView(spriteView);

        LinearLayout selectedTexts = new LinearLayout(this);
        selectedTexts.setOrientation(LinearLayout.VERTICAL);
        selectedTexts.setLayoutParams(new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        selectedName = new TextView(this);
        selectedName.setTextSize(15);
        selectedName.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        selectedName.setTextColor(Color.parseColor("#111111"));
        selectedMeta = new TextView(this);
        selectedMeta.setTextSize(11);
        selectedMeta.setTextColor(Color.parseColor("#444444"));
        selectedTexts.addView(selectedName);
        selectedTexts.addView(selectedMeta);
        selectedRow.addView(selectedTexts);
        root.addView(selectedRow);

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setPadding(0, dp(4), 0, dp(2));
        importCurrentBtn = new Button(this);
        importCurrentBtn.setText(I18n.s("Importar seleccionada"));
        importCurrentBtn.setAllCaps(false);
        importCurrentBtn.setTextSize(12);
        importCurrentBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { importSelected(); }
        });
        actionRow.addView(importCurrentBtn, new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        importAllBtn = new Button(this);
        importAllBtn.setText(I18n.s("Importar todas"));
        importAllBtn.setAllCaps(false);
        importAllBtn.setTextSize(12);
        importAllBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { importAll(); }
        });
        LinearLayout.LayoutParams allLp = new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        allLp.setMargins(dp(6), 0, 0, 0);
        actionRow.addView(importAllBtn, allLp);
        root.addView(actionRow);

        editBtn = new Button(this);
        editBtn.setText(I18n.s("Editar y guardar como nueva"));
        editBtn.setAllCaps(false);
        editBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (state.getSelectedCreature() == null) {
                    Toast.makeText(VaultActivity.this,
                        I18n.s("Selecciona una criatura primero"), Toast.LENGTH_SHORT).show();
                } else {
                    startActivity(new Intent(VaultActivity.this, EditCreatureActivity.class));
                }
            }
        });
        root.addView(editBtn, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        searchEdit = new EditText(this);
        searchEdit.setHint(I18n.s("Buscar por nombre, ID o tipo"));
        searchEdit.setSingleLine(true);
        searchEdit.setTextSize(14);
        searchEdit.setPadding(dp(8), dp(4), dp(8), dp(4));
        searchEdit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { if (!updatingUi) refreshList(); }
        });
        root.addView(searchEdit);

        FrameLayout listContainer = new FrameLayout(this);
        listContainer.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        listView = new ListView(this);
        listView.setDividerHeight(1);
        listView.setDivider(new android.graphics.drawable.ColorDrawable(
            Color.parseColor("#DADADA")));
        listView.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override public void onItemClick(android.widget.AdapterView<?> parent, View view,
                                              int position, long id) {
                Object o = parent.getItemAtPosition(position);
                if (o instanceof CreatureEntry) state.selectCreature(((CreatureEntry) o).id);
            }
        });
        listContainer.addView(listView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        emptyText = new TextView(this);
        emptyText.setTextSize(14);
        emptyText.setTextColor(Color.parseColor("#666666"));
        emptyText.setGravity(Gravity.CENTER);
        emptyText.setPadding(dp(20), dp(20), dp(20), dp(20));
        listContainer.addView(emptyText, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        listView.setEmptyView(emptyText);
        root.addView(listContainer);
        return root;
    }

    private void refreshUi() {
        updatingUi = true;
        summaryText.setText(I18n.s("Cargadas: ") + state.creatureCount()
            + I18n.s(" · Almacén local: ") + state.localCount()
            + I18n.s(" · Firmadas: ") + state.countSigned());
        localOnlyCheck.setChecked(showLocalOnly);
        localOnlyCheck.setText(I18n.s("Solo almacén local (") + state.localCount() + ")");
        signedOnlyCheck.setChecked(showSignedOnly);
        signedOnlyCheck.setText(I18n.s("Solo firmadas (") + state.countSigned() + ")");

        CreatureEntry selected = state.getSelectedCreature();
        if (selected == null) {
            spriteView.setImageDrawable(null);
            selectedName.setText(I18n.s("Ninguna criatura seleccionada"));
            selectedMeta.setText("");
        } else {
            spriteView.setImageBitmap(selected.getSpriteBitmap());
            selectedName.setText(selected.displayName() + " (" + selected.id + ")");
            selectedMeta.setText(selected.typeName + I18n.s(" · Evento ") + selected.eventIdHex
                + " · " + selected.signatureLabel()
                + (state.isLocal(selected.id) ? I18n.s(" · EN ALMACÉN LOCAL") : ""));
        }
        importCurrentBtn.setEnabled(selected != null);
        importAllBtn.setEnabled(state.hasCreatures());
        editBtn.setEnabled(selected != null);
        refreshList();
        updatingUi = false;
    }

    private void refreshList() {
        List<CreatureEntry> all = state.getSortedCreatures();
        String q = searchEdit.getText().toString().trim().toLowerCase(Locale.ROOT);
        List<CreatureEntry> filtered = new ArrayList<>();
        for (CreatureEntry c : all) {
            if (showLocalOnly && !state.isLocal(c.id)) continue;
            if (showSignedOnly && !c.isSignatureValid()) continue;
            if (q.isEmpty()
                || c.displayName().toLowerCase(Locale.ROOT).contains(q)
                || c.id.toLowerCase(Locale.ROOT).contains(q)
                || c.typeName.toLowerCase(Locale.ROOT).contains(q)
                || c.eventIdHex.toLowerCase(Locale.ROOT).contains(q)) {
                filtered.add(c);
            }
        }
        adapter.setItems(filtered, state.currentCreatureId, state.getLocalIds());
        if (!state.hasCreatures()) {
            emptyText.setText(I18n.s("No hay criaturas cargadas. Abre un backup o escanea una tarjeta."));
        } else if (showLocalOnly && state.localCount() == 0) {
            emptyText.setText(I18n.s("El almacén local está vacío.\nDesmarca «Solo almacén local» y pulsa «Importar todas»."));
        } else if (showSignedOnly && state.countSigned() == 0) {
            emptyText.setText(I18n.s("No hay criaturas con firma válida."));
        } else {
            emptyText.setText(I18n.s("No hay criaturas que coincidan con la búsqueda."));
        }
    }

    private void importSelected() {
        CreatureEntry selected = state.getSelectedCreature();
        if (selected == null) {
            Toast.makeText(this, I18n.s("Selecciona una criatura primero"), Toast.LENGTH_SHORT).show();
            return;
        }
        final List<String> ids = new ArrayList<>();
        ids.add(selected.id);
        final String name = selected.displayName();
        executor.execute(new Runnable() {
            @Override public void run() {
                final int added = state.importIdsToLocal(getApplicationContext(), ids);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        if (added < 0) {
                            Toast.makeText(VaultActivity.this,
                                I18n.s("No se pudo guardar en almacén local"),
                                Toast.LENGTH_LONG).show();
                            return;
                        }
                        Toast.makeText(VaultActivity.this, added > 0
                                ? "«" + name + I18n.s("» importada al almacén local")
                                : "«" + name + I18n.s("» ya estaba en el almacén local"),
                            Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    private void importAll() {
        if (!state.hasCreatures()) {
            Toast.makeText(this, I18n.s("No hay criaturas para importar"), Toast.LENGTH_SHORT).show();
            return;
        }
        executor.execute(new Runnable() {
            @Override public void run() {
                final int added = state.importAllToLocal(getApplicationContext());
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        if (added < 0) {
                            Toast.makeText(VaultActivity.this,
                                I18n.s("No se pudo guardar en almacén local"),
                                Toast.LENGTH_LONG).show();
                            return;
                        }
                        Toast.makeText(VaultActivity.this, added > 0
                                ? I18n.s("Importadas ") + added + I18n.s(" criaturas al almacén local")
                                : I18n.s("Todas las criaturas ya estaban en el almacén local"),
                            Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshUi();
    }

    @Override
    protected void onDestroy() {
        state.removeListener(stateListener);
        executor.shutdownNow();
        super.onDestroy();
    }

    private int dp(int value) {
        return UiChrome.dp(this, value);
    }
}
