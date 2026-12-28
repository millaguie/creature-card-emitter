package com.millaguie.creatureemitter;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.nfc.NfcAdapter;
import android.os.Bundle;
import android.provider.Settings;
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

public class MainActivity extends Activity {
    private static final int REQ_OPEN = 1001;

    private AppState state;
    private NfcAdapter nfcAdapter;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private Button openBtn;
    private ListView listView;
    private CreatureAdapter adapter;
    private EditText searchEdit;
    private TextView statusText;
    private TextView selectedName;
    private TextView selectedMeta;
    private TextView positionText;
    private TextView nfcStatus;
    private TextView emptyText;
    private ImageView spriteView;
    private Button prevBtn;
    private Button nextBtn;
    private CheckBox queueCheck;
    private boolean updatingUi = false;

    private final Runnable stateListener = new Runnable() {
        @Override public void run() {
            runOnUiThread(new Runnable() {
                @Override public void run() { refreshUi(); }
            });
        }
    };

    private final CardEmulator.Listener hceListener = new CardEmulator.Listener() {
        @Override public void onCardDeactivated(int reason, boolean wasRead) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    if (wasRead && state.queueMode) {
                        boolean moved = state.advance(1);
                        if (!moved) {
                            state.setQueueMode(false);
                            Toast.makeText(MainActivity.this,
                                "Última criatura de la lista", Toast.LENGTH_SHORT).show();
                            refreshUi();
                        }
                    }
                }
            });
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        state = AppState.get();
        nfcAdapter = NfcAdapter.getDefaultAdapter(this);
        setContentView(buildUi());
        adapter = new CreatureAdapter(this);
        listView.setAdapter(adapter);
        state.addListener(stateListener);
        refreshUi();
        loadPrefsAsync();
    }

    private void loadPrefsAsync() {
        executor.execute(new Runnable() {
            @Override public void run() {
                state.reloadFromPrefs(getApplicationContext());
                runOnUiThread(new Runnable() {
                    @Override public void run() { refreshUi(); }
                });
            }
        });
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(8), dp(16), dp(4));
        root.setBackgroundColor(Color.parseColor("#FAFAFA"));

        TextView appTitle = new TextView(this);
        appTitle.setText("Creature Emitter");
        appTitle.setTextSize(22);
        appTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        appTitle.setTextColor(Color.parseColor("#111111"));
        appTitle.setPadding(0, 0, 0, dp(8));
        root.addView(appTitle);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        openBtn = new Button(this);
        openBtn.setText("Abrir backups");
        openBtn.setAllCaps(false);
        openBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openBackups(); }
        });
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        topRow.addView(openBtn, lp1);

        Button remixBtn = new Button(this);
        remixBtn.setText("Backup remix");
        remixBtn.setAllCaps(false);
        remixBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, RemixActivity.class));
            }
        });
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp2.setMargins(dp(8), 0, 0, 0);
        topRow.addView(remixBtn, lp2);
        root.addView(topRow);

        statusText = new TextView(this);
        statusText.setTextSize(12);
        statusText.setTextColor(Color.parseColor("#555555"));
        statusText.setPadding(0, dp(4), 0, dp(6));
        root.addView(statusText);

        // Selected creature panel
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.HORIZONTAL);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setPadding(dp(10), dp(10), dp(10), dp(10));
        panel.setBackgroundColor(Color.parseColor("#EEF2F7"));

        spriteView = new ImageView(this);
        int imgSize = dp(76);
        LinearLayout.LayoutParams imgLp = new LinearLayout.LayoutParams(imgSize, imgSize);
        imgLp.setMargins(0, 0, dp(12), 0);
        spriteView.setLayoutParams(imgLp);
        spriteView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        spriteView.setBackgroundColor(Color.WHITE);
        spriteView.setPadding(dp(2), dp(2), dp(2), dp(2));

        LinearLayout panelTexts = new LinearLayout(this);
        panelTexts.setOrientation(LinearLayout.VERTICAL);
        panelTexts.setLayoutParams(new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        selectedName = new TextView(this);
        selectedName.setTextSize(18);
        selectedName.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        selectedName.setTextColor(Color.parseColor("#111111"));

        selectedMeta = new TextView(this);
        selectedMeta.setTextSize(12);
        selectedMeta.setTextColor(Color.parseColor("#444444"));
        selectedMeta.setPadding(0, dp(2), 0, 0);

        positionText = new TextView(this);
        positionText.setTextSize(12);
        positionText.setTextColor(Color.parseColor("#666666"));

        nfcStatus = new TextView(this);
        nfcStatus.setTextSize(12);
        nfcStatus.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        nfcStatus.setPadding(0, dp(4), 0, 0);

        panelTexts.addView(selectedName);
        panelTexts.addView(selectedMeta);
        panelTexts.addView(positionText);
        panelTexts.addView(nfcStatus);
        panel.addView(spriteView);
        panel.addView(panelTexts);
        root.addView(panel);

        // Navigation + queue mode
        LinearLayout navRow = new LinearLayout(this);
        navRow.setOrientation(LinearLayout.HORIZONTAL);
        navRow.setPadding(0, dp(8), 0, dp(2));
        prevBtn = new Button(this);
        prevBtn.setText("◀ Anterior");
        prevBtn.setAllCaps(false);
        prevBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { state.advance(-1); }
        });
        navRow.addView(prevBtn, new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        nextBtn = new Button(this);
        nextBtn.setText("Siguiente ▶");
        nextBtn.setAllCaps(false);
        nextBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { state.advance(1); }
        });
        LinearLayout.LayoutParams nextLp = new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nextLp.setMargins(dp(8), 0, 0, 0);
        navRow.addView(nextBtn, nextLp);
        root.addView(navRow);

        queueCheck = new CheckBox(this);
        queueCheck.setText("Modo todas: avanzar automáticamente tras cada lectura");
        queueCheck.setTextSize(13);
        queueCheck.setTextColor(Color.parseColor("#222222"));
        queueCheck.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                if (!updatingUi) {
                    if (isChecked && state.getSelectedCreature() == null && !state.creatures.isEmpty()) {
                        state.selectCreature(state.getSortedCreatures().get(0).id);
                    }
                    state.setQueueMode(isChecked);
                }
            }
        });
        root.addView(queueCheck);

        searchEdit = new EditText(this);
        searchEdit.setHint("Buscar por nombre, ID o tipo");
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
        FrameLayout.LayoutParams listLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        listContainer.addView(listView, listLp);

        emptyText = new TextView(this);
        emptyText.setTextSize(14);
        emptyText.setTextColor(Color.parseColor("#666666"));
        emptyText.setGravity(Gravity.CENTER);
        emptyText.setPadding(dp(20), dp(20), dp(20), dp(20));
        listContainer.addView(emptyText, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        listView.setEmptyView(emptyText);
        root.addView(listContainer);

        UiInsets.apply(root);
        return root;
    }

    private void refreshUi() {
        updatingUi = true;
        boolean nfcEnabled = nfcAdapter != null && nfcAdapter.isEnabled();

        if (state.backups.isEmpty()) {
            statusText.setText("No hay backups cargados. Abre uno o varios .journal exportados.");
        } else {
            String s = "Backups: " + state.backups.size()
                + " · Criaturas: " + state.creatures.size()
                + " · Identidades: " + state.identities.size();
            if (!state.loadErrors.isEmpty()) s += "\nError: " + state.loadErrors.get(0);
            statusText.setText(s);
        }

        queueCheck.setChecked(state.queueMode);

        CreatureEntry selected = state.getSelectedCreature();
        List<CreatureEntry> sorted = state.getSortedCreatures();
        int idx = state.getSelectedIndex();
        int total = sorted.size();

        if (selected == null) {
            spriteView.setImageDrawable(null);
            selectedName.setText("Ninguna criatura seleccionada");
            selectedMeta.setText("");
            positionText.setText("");
            nfcStatus.setText("Carga un backup para empezar.");
            nfcStatus.setTextColor(Color.parseColor("#666666"));
        } else {
            spriteView.setImageBitmap(selected.getSpriteBitmap());
            selectedName.setText(selected.displayName());
            selectedMeta.setText("ID " + selected.id + " · " + selected.typeName
                + " · Evento " + selected.eventIdHex
                + " · " + (selected.verified ? "VERIFIED" : "UNVERIFIED")
                + (selected.getSecret().isEmpty() ? " · sin secret" : " · secret ✓"));
            positionText.setText((idx + 1) + " / " + total
                + (state.queueMode ? " · modo todas" : ""));
            if (nfcAdapter == null) {
                nfcStatus.setText("Este dispositivo no tiene NFC.");
                nfcStatus.setTextColor(Color.parseColor("#B00020"));
            } else if (!nfcEnabled) {
                nfcStatus.setText("NFC desactivado. Toca aquí para activarlo.");
                nfcStatus.setTextColor(Color.parseColor("#B00020"));
            } else {
                nfcStatus.setText("NFC listo: exponiendo «" + selected.displayName()
                    + "». Acerca el otro móvil a la parte trasera.");
                nfcStatus.setTextColor(Color.parseColor("#1B5E20"));
            }
        }

        boolean canOpenNfcSettings = selected != null && nfcAdapter != null && !nfcEnabled;
        nfcStatus.setOnClickListener(canOpenNfcSettings ? new View.OnClickListener() {
            @Override public void onClick(View v) { openNfcSettings(); }
        } : null);
        nfcStatus.setClickable(canOpenNfcSettings);

        prevBtn.setEnabled(selected != null && idx > 0);
        nextBtn.setEnabled(selected != null && idx >= 0 && idx < total - 1);

        refreshList();
        updatingUi = false;
    }

    private void refreshList() {
        List<CreatureEntry> all = state.getSortedCreatures();
        String q = searchEdit.getText().toString().trim().toLowerCase(Locale.ROOT);
        List<CreatureEntry> filtered = new ArrayList<>();
        for (CreatureEntry c : all) {
            if (q.isEmpty()
                || c.displayName().toLowerCase(Locale.ROOT).contains(q)
                || c.id.toLowerCase(Locale.ROOT).contains(q)
                || c.typeName.toLowerCase(Locale.ROOT).contains(q)
                || c.eventIdHex.toLowerCase(Locale.ROOT).contains(q)) {
                filtered.add(c);
            }
        }
        adapter.setItems(filtered, state.currentCreatureId);
        emptyText.setText(state.backups.isEmpty()
            ? "Abre uno o varios backups .journal para empezar."
            : "No hay criaturas que coincidan con la búsqueda.");
    }

    private void openBackups() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(intent, REQ_OPEN);
        } catch (Exception e) {
            Toast.makeText(this, "No se pudo abrir el selector de archivos: " + e,
                Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_OPEN || resultCode != RESULT_OK || data == null) return;
        final List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri u = clip.getItemAt(i).getUri();
                if (u != null) uris.add(u);
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        if (uris.isEmpty()) return;

        for (Uri u : uris) {
            try {
                getContentResolver().takePersistableUriPermission(
                    u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
        }

        openBtn.setEnabled(false);
        statusText.setText("Cargando backups...");
        executor.execute(new Runnable() {
            @Override public void run() {
                final List<String> errors = state.loadFromUris(getApplicationContext(), uris);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        openBtn.setEnabled(true);
                        refreshUi();
                        if (errors.isEmpty()) {
                            Toast.makeText(MainActivity.this,
                                "Backups cargados: " + state.backups.size()
                                    + " · Criaturas: " + state.creatures.size(),
                                Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(MainActivity.this,
                                "Algún backup no se pudo leer: " + errors.get(0),
                                Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        });
    }

    private void openNfcSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_NFC_SETTINGS));
        } catch (Exception e) {
            Toast.makeText(this, "No se pudo abrir los ajustes NFC", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        nfcAdapter = NfcAdapter.getDefaultAdapter(this);
        CardEmulator.setListener(hceListener);
        refreshUi();
    }

    @Override
    protected void onPause() {
        CardEmulator.setListener(null);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        state.removeListener(stateListener);
        executor.shutdownNow();
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
