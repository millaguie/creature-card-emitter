package com.millaguie.creatureemitter;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class RemixActivity extends Activity {
    private static final int REQ_CREATE = 2001;
    private static final String NEW_PLAYER_KEY = "__new_player__";

    private AppState state;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private TextView infoText;
    private RadioGroup identityGroup;
    private Button renameIdentityBtn;
    private CheckBox markPendingCheck;
    private TextView summaryText;
    private Button saveBtn;
    private TextView statusText;
    private boolean rebuilding = false;
    private String selectedKey;
    private String pendingJson;
    private int pendingTotal;
    private int pendingNew;
    private boolean pendingMarkNew;
    private String pendingIdentityLabel;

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
        if (savedInstanceState == null) pendingFile().delete();
        if (savedInstanceState != null) {
            pendingTotal = savedInstanceState.getInt("pending_total", 0);
            pendingNew = savedInstanceState.getInt("pending_new", 0);
            pendingMarkNew = savedInstanceState.getBoolean("pending_mark_new", false);
            pendingIdentityLabel = savedInstanceState.getString("pending_identity", "");
        }
        setTitle(I18n.s("Backup remix"));
        setContentView(buildUi());
        // NoActionBar theme: the in-layout title is drawn below the status bar via UiInsets.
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
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#FAFAFA"));
        scroll.setClipToPadding(false);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(14), dp(16), dp(20));
        scroll.addView(root, new ScrollView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        UiChrome.addHeader(this, root, I18n.s("Backup remix"),
            I18n.s("Fusiona backups, elige identidad y guarda un .journal nuevo"));

        infoText = new TextView(this);
        infoText.setTextSize(14);
        infoText.setTextColor(Color.parseColor("#333333"));
        infoText.setPadding(0, 0, 0, dp(12));
        root.addView(infoText);

        TextView label = new TextView(this);
        label.setText(I18n.s("Identidad del jugador para el backup remix:"));
        label.setTextSize(15);
        label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        label.setTextColor(Color.parseColor("#111111"));
        root.addView(label);

        identityGroup = new RadioGroup(this);
        identityGroup.setPadding(0, dp(4), 0, dp(8));
        identityGroup.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(RadioGroup group, int checkedId) {
                if (rebuilding) return;
                View v = group.findViewById(checkedId);
                if (v != null && v.getTag() instanceof String) {
                    selectedKey = (String) v.getTag();
                    updateSummary();
                }
            }
        });
        root.addView(identityGroup);

        renameIdentityBtn = new Button(this);
        renameIdentityBtn.setText(I18n.s("Renombrar identidad seleccionada"));
        renameIdentityBtn.setAllCaps(false);
        renameIdentityBtn.setTextSize(13);
        renameIdentityBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showRenameIdentityDialog(); }
        });
        root.addView(renameIdentityBtn, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        markPendingCheck = new CheckBox(this);
        markPendingCheck.setText(
            I18n.s("Marcar como out-of-sync (pending) las criaturas nuevas para esta identidad"));
        markPendingCheck.setTextSize(13);
        markPendingCheck.setTextColor(Color.parseColor("#222222"));
        markPendingCheck.setPadding(0, dp(4), 0, dp(6));
        markPendingCheck.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                if (!rebuilding) updateSummary();
            }
        });
        root.addView(markPendingCheck);

        summaryText = new TextView(this);
        summaryText.setTextSize(14);
        summaryText.setTextColor(Color.parseColor("#111111"));
        summaryText.setPadding(0, dp(8), 0, dp(12));
        root.addView(summaryText);

        saveBtn = new Button(this);
        saveBtn.setText(I18n.s("Guardar backup remix (.journal)"));
        saveBtn.setAllCaps(false);
        saveBtn.setTextSize(15);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { generateRemix(); }
        });
        root.addView(saveBtn, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        statusText = new TextView(this);
        statusText.setTextSize(12);
        statusText.setTextColor(Color.parseColor("#555555"));
        statusText.setPadding(0, dp(12), 0, 0);
        root.addView(statusText);

        UiInsets.apply(scroll);
        return scroll;
    }

    private void refreshUi() {
        rebuilding = true;
        List<Identity> identitiesSnapshot = state.getIdentitiesSnapshot();
        if (state.backupCount() == 0 && state.localCount() == 0) {
            infoText.setText(I18n.s("No hay backups ni criaturas en el almacén local. ")
                + I18n.s("Vuelve y abre uno o varios .journal."));
        } else {
            infoText.setText(I18n.s("Backups cargados: ") + state.backupCount()
                + I18n.s(" · Criaturas únicas: ") + state.creatureCount()
                + I18n.s(" · Identidades disponibles: ") + identitiesSnapshot.size()
                + I18n.s(" · Almacén local: ") + state.localCount()
                + I18n.s("\nSe fusionan todas las criaturas (incluido el almacén local); ")
                + I18n.s("se conserva una sola identidad y el backup reemplazará el journal al importarlo."));
        }

        List<String> keys = new ArrayList<>();
        for (Identity identity : identitiesSnapshot) keys.add(identity.key);
        keys.add(NEW_PLAYER_KEY);
        if (selectedKey == null || !keys.contains(selectedKey)) {
            selectedKey = identitiesSnapshot.isEmpty()
                ? NEW_PLAYER_KEY : identitiesSnapshot.get(0).key;
        }

        identityGroup.removeAllViews();
        for (String key : keys) {
            RadioButton rb = new RadioButton(this);
            rb.setId(View.generateViewId());
            rb.setTag(key);
            if (NEW_PLAYER_KEY.equals(key)) {
                rb.setText(I18n.s("Sin identidad / jugador nuevo (se registrará al sincronizar)"));
            } else {
                Identity identity = state.findIdentity(key);
                rb.setText(identity != null ? identity.label() : key);
            }
            rb.setTextSize(13);
            rb.setPadding(0, dp(2), 0, dp(2));
            identityGroup.addView(rb);
            if (key.equals(selectedKey)) rb.setChecked(true);
        }
        rebuilding = false;
        updateSummary();
    }

    private void showRenameIdentityDialog() {
        final Identity identity = NEW_PLAYER_KEY.equals(selectedKey)
            ? null : state.findIdentity(selectedKey);
        if (identity == null) {
            Toast.makeText(this, I18n.s("Selecciona una identidad guardada para renombrarla"),
                Toast.LENGTH_SHORT).show();
            return;
        }
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(identity.customName);
        input.setHint(identity.username.isEmpty() ? identity.playerId : identity.username);
        new AlertDialog.Builder(this)
            .setTitle(I18n.s("Nombre para la identidad ") + identity.playerId)
            .setMessage(I18n.s("Este nombre se guarda en la app y se usa al elegir la identidad en el remix."))
            .setView(input)
            .setPositiveButton(I18n.s("Guardar"), new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    boolean renamed = state.renameIdentity(getApplicationContext(), identity.key,
                        input.getText().toString());
                    if (!renamed) {
                        Toast.makeText(RemixActivity.this,
                            I18n.s("No se pudo renombrar la identidad"),
                            Toast.LENGTH_LONG).show();
                    }
                    refreshUi();
                }
            })
            .setNegativeButton(I18n.s("Cancelar"), null)
            .show();
    }

    private void updateSummary() {
        Identity chosen = NEW_PLAYER_KEY.equals(selectedKey)
            ? null : state.findIdentity(selectedKey);
        renameIdentityBtn.setEnabled(chosen != null);
        int total = state.creatureCount();
        int newCount = state.countNewForIdentity(chosen);
        String identityLabel = chosen == null
            ? I18n.s("Sin identidad (jugador nuevo)") : chosen.label();
        String pendingState = markPendingCheck.isChecked()
            ? I18n.s("sí, se marcarán como pending para sincronizar")
            : I18n.s("no, se conservarán como ya sincronizadas");
        summaryText.setText(I18n.s("Total de criaturas en el remix: ") + total
            + I18n.s("\nCriaturas nuevas para la identidad: ") + newCount
            + I18n.s("\nYa presentes en la identidad: ") + Math.max(0, total - newCount)
            + I18n.s("\nIdentidad elegida: ") + identityLabel
            + I18n.s("\nOut-of-sync (nuevas): ") + pendingState);
        saveBtn.setEnabled(total > 0);
    }

    private void generateRemix() {
        if (!state.hasCreatures()) {
            Toast.makeText(this, I18n.s("No hay criaturas cargadas"), Toast.LENGTH_SHORT).show();
            return;
        }
        final Identity chosen = NEW_PLAYER_KEY.equals(selectedKey)
            ? null : state.findIdentity(selectedKey);
        final boolean markNew = markPendingCheck.isChecked();
        final List<LoadedBackup> snapshot = state.getSourcesForRemix();
        saveBtn.setEnabled(false);
        statusText.setText(I18n.s("Generando backup remix..."));
        executor.execute(new Runnable() {
            @Override public void run() {
                try {
                    final JournalRemix.Result result = JournalRemix.build(snapshot, chosen, markNew);
                    final String json = result.json.toString();
                    writePendingFile(json);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            pendingJson = json;
                            pendingTotal = result.total;
                            pendingNew = result.newCount;
                            pendingMarkNew = markNew;
                            pendingIdentityLabel = result.identityLabel;
                            launchCreateDocument();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            statusText.setText(I18n.s("Error al generar el remix: ") + e.getMessage());
                            updateSummary();
                        }
                    });
                }
            }
        });
    }

    private void launchCreateDocument() {
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/octet-stream");
        intent.putExtra(Intent.EXTRA_TITLE, "creature_journal_remix_" + stamp + ".journal");
        try {
            startActivityForResult(intent, REQ_CREATE);
        } catch (Exception e) {
            pendingJson = null;
            statusText.setText(I18n.s("No se pudo abrir el selector de destino: ") + e);
            updateSummary();
        }
    }

    private File pendingFile() {
        return new File(getCacheDir(), "remix_pending.json");
    }

    private void writePendingFile(String json) {
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(pendingFile())) {
            out.write(json.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    private String readPendingFile() {
        try (java.io.FileInputStream in = new java.io.FileInputStream(pendingFile())) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("pending_total", pendingTotal);
        outState.putInt("pending_new", pendingNew);
        outState.putBoolean("pending_mark_new", pendingMarkNew);
        outState.putString("pending_identity", pendingIdentityLabel);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_CREATE) return;
        String restoredJson = pendingJson;
        if (restoredJson == null) restoredJson = readPendingFile();
        if (resultCode != RESULT_OK || data == null || data.getData() == null || restoredJson == null) {
            pendingJson = null;
            pendingFile().delete();
            statusText.setText(I18n.s("Guardado cancelado."));
            updateSummary();
            return;
        }
        final Uri out = data.getData();
        final String json = restoredJson;
        final int total = pendingTotal;
        final int newCount = pendingNew;
        final boolean markNew = pendingMarkNew;
        final String identityLabel = pendingIdentityLabel;
        pendingJson = null;
        statusText.setText(I18n.s("Guardando backup remix..."));
        executor.execute(new Runnable() {
            @Override public void run() {
                try {
                    OutputStream os = getContentResolver().openOutputStream(out, "wt");
                    if (os == null) throw new Exception(I18n.s("no se pudo abrir el destino"));
                    try {
                        os.write(json.getBytes(StandardCharsets.UTF_8));
                        os.flush();
                    } finally {
                        os.close();
                    }
                    pendingFile().delete();
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            statusText.setText(I18n.s("Backup remix guardado: ") + total
                                + I18n.s(" criaturas · ") + newCount + I18n.s(" nuevas para la identidad")
                                + (markNew ? I18n.s(" (marcadas como pending)")
                                           : I18n.s(" (no marcadas como pending)"))
                                + I18n.s(".\nIdentidad: ") + identityLabel
                                + I18n.s("\nArchivo: ") + out);
                            Toast.makeText(RemixActivity.this,
                                I18n.s("Backup remix guardado (") + total + I18n.s(" criaturas)"),
                                Toast.LENGTH_LONG).show();
                            updateSummary();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            statusText.setText(I18n.s("Error al guardar: ") + e.getMessage());
                            updateSummary();
                        }
                    });
                }
            }
        });
    }

    @Override
    protected void onDestroy() {
        state.removeListener(stateListener);
        if (!isChangingConfigurations()) {
            pendingFile().delete();
        }
        executor.shutdownNow();
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
