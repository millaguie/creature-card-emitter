package com.millaguie.creatureemitter;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.nfc.NfcAdapter;
import android.nfc.cardemulation.CardEmulation;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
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

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int REQ_SYSTEM_PICKER = 1001;
    private boolean waitingForStoragePermission = false;

    private AppState state;
    private NfcAdapter nfcAdapter;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private Button openBtn;
    private ListView listView;
    private CreatureAdapter adapter;
    private EditText searchEdit;
    private TextView statusText;
    private TextView signatureWarning;
    private TextView selectedName;
    private TextView selectedMeta;
    private TextView positionText;
    private TextView nfcStatus;
    private TextView emptyText;
    private ImageView spriteView;
    private Button prevBtn;
    private Button nextBtn;
    private Button importCurrentBtn;
    private Button importAllBtn;
    private CheckBox queueCheck;
    private CheckBox localOnlyCheck;
    private boolean updatingUi = false;
    private boolean showLocalOnly = false;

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

        signatureWarning = new TextView(this);
        signatureWarning.setTextSize(12);
        signatureWarning.setTextColor(Color.parseColor("#7A4B00"));
        signatureWarning.setBackgroundColor(Color.parseColor("#FFF3CD"));
        signatureWarning.setPadding(dp(8), dp(6), dp(8), dp(6));
        signatureWarning.setText("⚠ Aviso: tarjetas sin firma. La app del móvil no las importará "
            + "como verificadas (salvo activar «Scan unverified cards» o los 10 toques). "
            + "El badge acepta el contenido grabado en una NTAG216 física, pero no lee la "
            + "emulación HCE Type 4 del móvil.");
        signatureWarning.setVisibility(View.GONE);
        root.addView(signatureWarning);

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

        LinearLayout importRow = new LinearLayout(this);
        importRow.setOrientation(LinearLayout.HORIZONTAL);
        importRow.setPadding(0, dp(2), 0, dp(2));
        importCurrentBtn = new Button(this);
        importCurrentBtn.setText("Importar al almacén");
        importCurrentBtn.setAllCaps(false);
        importCurrentBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { importSelectedToLocal(); }
        });
        importRow.addView(importCurrentBtn, new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        importAllBtn = new Button(this);
        importAllBtn.setText("Importar todas");
        importAllBtn.setAllCaps(false);
        importAllBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { importAllToLocal(); }
        });
        LinearLayout.LayoutParams importAllLp = new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        importAllLp.setMargins(dp(8), 0, 0, 0);
        importRow.addView(importAllBtn, importAllLp);
        root.addView(importRow);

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

        localOnlyCheck = new CheckBox(this);
        localOnlyCheck.setTextSize(13);
        localOnlyCheck.setTextColor(Color.parseColor("#222222"));
        localOnlyCheck.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                if (!updatingUi) {
                    showLocalOnly = isChecked;
                    refreshList();
                }
            }
        });
        root.addView(localOnlyCheck);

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
                if (o instanceof CreatureEntry) {
                    CreatureEntry c = (CreatureEntry) o;
                    state.selectCreature(c.id);
                    Toast.makeText(MainActivity.this,
                        "Emitiendo por NFC: " + c.displayName(), Toast.LENGTH_SHORT).show();
                }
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

        if (state.backups.isEmpty() && state.localCount() == 0) {
            statusText.setText("No hay backups cargados. Abre uno o varios .journal exportados.");
        } else {
            String s = "Backups: " + state.backups.size()
                + " · Criaturas: " + state.creatures.size()
                + " · Identidades: " + state.identities.size()
                + " · Almacén local: " + state.localCount();
            if (!state.loadErrors.isEmpty()) s += "\nError: " + state.loadErrors.get(0);
            statusText.setText(s);
        }

        signatureWarning.setVisibility(state.hasUnsignedCards() ? View.VISIBLE : View.GONE);
        queueCheck.setChecked(state.queueMode);
        localOnlyCheck.setChecked(showLocalOnly);
        localOnlyCheck.setText("Ver solo almacén local (" + state.localCount() + ")");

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
                + (selected.getSecret().isEmpty() ? " · sin secret" : " · secret ✓")
                + (state.isLocal(selected.id) ? " · EN ALMACÉN LOCAL" : ""));
            positionText.setText((idx + 1) + " / " + total
                + (state.queueMode ? " · modo todas" : ""));
            if (nfcAdapter == null) {
                nfcStatus.setText("Este dispositivo no tiene NFC.");
                nfcStatus.setTextColor(Color.parseColor("#B00020"));
            } else if (!nfcEnabled) {
                nfcStatus.setText("NFC desactivado. Toca aquí para activarlo.");
                nfcStatus.setTextColor(Color.parseColor("#B00020"));
            } else {
                nfcStatus.setText("NFC listo: emitiendo «" + selected.displayName()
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
        importCurrentBtn.setEnabled(selected != null);
        importAllBtn.setEnabled(!state.creatures.isEmpty());

        refreshList();
        updatingUi = false;
    }

    private void refreshList() {
        List<CreatureEntry> all = state.getSortedCreatures();
        String q = searchEdit.getText().toString().trim().toLowerCase(Locale.ROOT);
        List<CreatureEntry> filtered = new ArrayList<>();
        for (CreatureEntry c : all) {
            if (showLocalOnly && !state.isLocal(c.id)) continue;
            if (q.isEmpty()
                || c.displayName().toLowerCase(Locale.ROOT).contains(q)
                || c.id.toLowerCase(Locale.ROOT).contains(q)
                || c.typeName.toLowerCase(Locale.ROOT).contains(q)
                || c.eventIdHex.toLowerCase(Locale.ROOT).contains(q)) {
                filtered.add(c);
            }
        }
        adapter.setItems(filtered, state.currentCreatureId, state.getLocalIds());
        if (state.backups.isEmpty() && state.localCount() == 0) {
            emptyText.setText("Abre uno o varios backups .journal para empezar.");
        } else if (showLocalOnly && state.localCount() == 0) {
            emptyText.setText("El almacén local está vacío. Pulsa «Importar al almacén» o «Importar todas».");
        } else {
            emptyText.setText("No hay criaturas que coincidan con la búsqueda.");
        }
    }

    private void importSelectedToLocal() {
        CreatureEntry selected = state.getSelectedCreature();
        if (selected == null) {
            Toast.makeText(this, "Selecciona una criatura primero", Toast.LENGTH_SHORT).show();
            return;
        }
        List<String> ids = new ArrayList<>();
        ids.add(selected.id);
        int added = state.importIdsToLocal(this, ids);
        Toast.makeText(this, added > 0
                ? "«" + selected.displayName() + "» importada al almacén local"
                : "«" + selected.displayName() + "» ya estaba en el almacén local",
            Toast.LENGTH_SHORT).show();
        refreshUi();
    }

    private void importAllToLocal() {
        if (state.creatures.isEmpty()) {
            Toast.makeText(this, "No hay criaturas para importar", Toast.LENGTH_SHORT).show();
            return;
        }
        int added = state.importAllToLocal(this);
        Toast.makeText(this, added > 0
                ? "Importadas " + added + " criaturas al almacén local"
                : "Todas las criaturas ya estaban en el almacén local",
            Toast.LENGTH_SHORT).show();
        refreshUi();
    }

    private static final class BackupFile {
        final String name;
        final Uri uri;
        final long size;
        final long modified;
        final String label;

        BackupFile(String name, Uri uri, long size, long modified, String label) {
            this.name = name;
            this.uri = uri;
            this.size = size;
            this.modified = modified;
            this.label = label;
        }
    }

    private void openBackups() {
        if (Build.VERSION.SDK_INT >= 30) {
            if (!Environment.isExternalStorageManager()) {
                requestAllFilesAccess();
                return;
            }
            showBackupPicker();
        } else {
            launchSystemPicker();
        }
    }

    private void requestAllFilesAccess() {
        new AlertDialog.Builder(this)
            .setTitle("Acceso a Descargas")
            .setMessage("Para abrir directamente la carpeta de backups y mostrar solo archivos "
                + ".journal/.json, concede a la app acceso a todos los archivos. Solo se usa para "
                + "leer Descargas; la app no tiene permiso de Internet.")
            .setPositiveButton("Conceder", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    waitingForStoragePermission = true;
                    try {
                        Intent intent = new Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:" + getPackageName()));
                        startActivity(intent);
                    } catch (Exception e) {
                        try {
                            startActivity(new Intent(
                                Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                        } catch (Exception e2) {
                            waitingForStoragePermission = false;
                            Toast.makeText(MainActivity.this,
                                "No se pudo abrir los ajustes de acceso a archivos: " + e2,
                                Toast.LENGTH_LONG).show();
                        }
                    }
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    /** Lists only .journal/.json files in the default backup directory (Download). */
    private void showBackupPicker() {
        File dir = new File(Environment.getExternalStorageDirectory(),
            Environment.DIRECTORY_DOWNLOADS);
        List<BackupFile> found = new ArrayList<>();
        File[] raw = dir.listFiles();
        if (raw != null) {
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());
            for (File f : raw) {
                if (f == null || !f.isFile()) continue;
                String name = f.getName();
                String lower = name.toLowerCase(Locale.ROOT);
                if (!lower.endsWith(".journal") && !lower.endsWith(".json")) continue;
                long size = f.length();
                long modified = f.lastModified();
                String sizeStr = size >= 1024
                    ? String.format(Locale.US, "%.1f kB", size / 1024.0)
                    : size + " B";
                String label = name + "\n" + sizeStr
                    + (modified > 0 ? " · " + fmt.format(new Date(modified)) : "");
                found.add(new BackupFile(name, Uri.fromFile(f), size, modified, label));
            }
        }
        final List<BackupFile> files = found;
        Collections.sort(files, new Comparator<BackupFile>() {
            @Override public int compare(BackupFile a, BackupFile b) {
                int c = Long.compare(b.modified, a.modified);
                return c != 0 ? c : a.name.compareToIgnoreCase(b.name);
            }
        });
        if (files.isEmpty()) {
            new AlertDialog.Builder(this)
                .setTitle("Sin backups compatibles")
                .setMessage("No hay archivos .journal ni .json en:\n"
                    + dir.getAbsolutePath()
                    + "\n\nPuedes buscar en otra carpeta con el selector del sistema.")
                .setPositiveButton("Selector del sistema", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        launchSystemPicker();
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
            return;
        }

        final String[] labels = new String[files.size()];
        for (int i = 0; i < files.size(); i++) labels[i] = files.get(i).label;
        final boolean[] checked = new boolean[files.size()];
        new AlertDialog.Builder(this)
            .setTitle("Backups en Descargas (.journal / .json)")
            .setMultiChoiceItems(labels, checked, new DialogInterface.OnMultiChoiceClickListener() {
                @Override public void onClick(DialogInterface dialog, int which, boolean isChecked) {
                    checked[which] = isChecked;
                }
            })
            .setPositiveButton("Cargar", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    List<Uri> selected = new ArrayList<>();
                    for (int i = 0; i < files.size(); i++) {
                        if (checked[i]) selected.add(files.get(i).uri);
                    }
                    if (selected.isEmpty()) {
                        Toast.makeText(MainActivity.this,
                            "Selecciona al menos un backup", Toast.LENGTH_SHORT).show();
                    } else {
                        loadBackupUris(selected);
                    }
                }
            })
            .setNeutralButton("Otro archivo...", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    launchSystemPicker();
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    private void launchSystemPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
            "application/json", "application/octet-stream"
        });
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        if (Build.VERSION.SDK_INT < 30) {
            try {
                Uri downloads = DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents",
                    "primary:" + Environment.DIRECTORY_DOWNLOADS);
                intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, downloads);
            } catch (Exception ignored) {
            }
        }
        try {
            startActivityForResult(intent, REQ_SYSTEM_PICKER);
        } catch (Exception e) {
            Toast.makeText(this, "No se pudo abrir el selector de archivos: " + e,
                Toast.LENGTH_LONG).show();
        }
    }

    private void loadBackupUris(final List<Uri> uris) {
        if (uris == null || uris.isEmpty()) return;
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

    private void loadUriList(List<Uri> uris) {
        if (uris == null || uris.isEmpty()) return;
        for (Uri u : uris) {
            if (u == null) continue;
            if ("content".equals(u.getScheme())) {
                try {
                    getContentResolver().takePersistableUriPermission(
                        u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception ignored) {
                }
            }
        }
        loadBackupUris(uris);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_SYSTEM_PICKER || resultCode != RESULT_OK || data == null) return;
        final List<Uri> selected = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri u = clip.getItemAt(i).getUri();
                if (u != null) selected.add(u);
            }
        } else if (data.getData() != null) {
            selected.add(data.getData());
        }
        loadUriList(selected);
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
        if (nfcAdapter != null) {
            try {
                CardEmulation.getInstance(nfcAdapter).setPreferredService(this,
                    new ComponentName(this, NdefHceService.class));
            } catch (Exception ignored) {
            }
        }
        CardEmulator.setListener(hceListener);
        refreshUi();
        if (waitingForStoragePermission) {
            waitingForStoragePermission = false;
            if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) {
                showBackupPicker();
            } else {
                Toast.makeText(this, "Permiso de acceso a archivos no concedido",
                    Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    protected void onPause() {
        if (nfcAdapter != null) {
            try {
                CardEmulation.getInstance(nfcAdapter).unsetPreferredService(this);
            } catch (Exception ignored) {
            }
        }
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
