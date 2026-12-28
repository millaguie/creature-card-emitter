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
                @Override public void run() { refreshUi(); }
            });
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        state = AppState.get();
        setTitle("Backup remix");
        setContentView(buildUi());
        // NoActionBar theme: the in-layout title is drawn below the status bar via UiInsets.
        state.addListener(stateListener);
        refreshUi();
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

        UiChrome.addHeader(this, root, "Backup remix",
            "Fusiona backups, elige identidad y guarda un .journal nuevo");

        infoText = new TextView(this);
        infoText.setTextSize(14);
        infoText.setTextColor(Color.parseColor("#333333"));
        infoText.setPadding(0, 0, 0, dp(12));
        root.addView(infoText);

        TextView label = new TextView(this);
        label.setText("Identidad del jugador para el backup remix:");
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
        renameIdentityBtn.setText("Renombrar identidad seleccionada");
        renameIdentityBtn.setAllCaps(false);
        renameIdentityBtn.setTextSize(13);
        renameIdentityBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showRenameIdentityDialog(); }
        });
        root.addView(renameIdentityBtn, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        markPendingCheck = new CheckBox(this);
        markPendingCheck.setText(
            "Marcar como out-of-sync (pending) las criaturas nuevas para esta identidad");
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
        saveBtn.setText("Guardar backup remix (.journal)");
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
        if (state.backups.isEmpty() && state.localCount() == 0) {
            infoText.setText("No hay backups ni criaturas en el almacén local. "
                + "Vuelve y abre uno o varios .journal.");
        } else {
            infoText.setText("Backups cargados: " + state.backups.size()
                + " · Criaturas únicas: " + state.creatures.size()
                + " · Identidades disponibles: " + state.identities.size()
                + " · Almacén local: " + state.localCount()
                + "\nSe fusionan todas las criaturas (incluido el almacén local); "
                + "se conserva una sola identidad y el backup reemplazará el journal al importarlo.");
        }

        List<String> keys = new ArrayList<>();
        for (Identity identity : state.identities) keys.add(identity.key);
        keys.add(NEW_PLAYER_KEY);
        if (selectedKey == null || !keys.contains(selectedKey)) {
            selectedKey = state.identities.isEmpty()
                ? NEW_PLAYER_KEY : state.identities.get(0).key;
        }

        identityGroup.removeAllViews();
        for (String key : keys) {
            RadioButton rb = new RadioButton(this);
            rb.setId(View.generateViewId());
            rb.setTag(key);
            if (NEW_PLAYER_KEY.equals(key)) {
                rb.setText("Sin identidad / jugador nuevo (se registrará al sincronizar)");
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
            Toast.makeText(this, "Selecciona una identidad guardada para renombrarla",
                Toast.LENGTH_SHORT).show();
            return;
        }
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(identity.customName);
        input.setHint(identity.username.isEmpty() ? identity.playerId : identity.username);
        new AlertDialog.Builder(this)
            .setTitle("Nombre para la identidad " + identity.playerId)
            .setMessage("Este nombre se guarda en la app y se usa al elegir la identidad en el remix.")
            .setView(input)
            .setPositiveButton("Guardar", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    state.renameIdentity(getApplicationContext(), identity.key,
                        input.getText().toString());
                    refreshUi();
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    private void updateSummary() {
        Identity chosen = NEW_PLAYER_KEY.equals(selectedKey)
            ? null : state.findIdentity(selectedKey);
        renameIdentityBtn.setEnabled(chosen != null);
        int total = state.creatures.size();
        int newCount = state.countNewForIdentity(chosen);
        String identityLabel = chosen == null
            ? "Sin identidad (jugador nuevo)" : chosen.label();
        String pendingState = markPendingCheck.isChecked()
            ? "sí, se marcarán como pending para sincronizar"
            : "no, se conservarán como ya sincronizadas";
        summaryText.setText("Total de criaturas en el remix: " + total
            + "\nCriaturas nuevas para la identidad: " + newCount
            + "\nYa presentes en la identidad: " + Math.max(0, total - newCount)
            + "\nIdentidad elegida: " + identityLabel
            + "\nOut-of-sync (nuevas): " + pendingState);
        saveBtn.setEnabled(total > 0);
    }

    private void generateRemix() {
        if (state.creatures.isEmpty()) {
            Toast.makeText(this, "No hay criaturas cargadas", Toast.LENGTH_SHORT).show();
            return;
        }
        final Identity chosen = NEW_PLAYER_KEY.equals(selectedKey)
            ? null : state.findIdentity(selectedKey);
        final boolean markNew = markPendingCheck.isChecked();
        final List<LoadedBackup> snapshot = state.getSourcesForRemix();
        saveBtn.setEnabled(false);
        statusText.setText("Generando backup remix...");
        executor.execute(new Runnable() {
            @Override public void run() {
                try {
                    final JournalRemix.Result result = JournalRemix.build(snapshot, chosen, markNew);
                    final String json = result.json.toString();
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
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
                            statusText.setText("Error al generar el remix: " + e.getMessage());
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
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, "creature_journal_remix_" + stamp + ".journal");
        try {
            startActivityForResult(intent, REQ_CREATE);
        } catch (Exception e) {
            pendingJson = null;
            statusText.setText("No se pudo abrir el selector de destino: " + e);
            updateSummary();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_CREATE) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null || pendingJson == null) {
            pendingJson = null;
            statusText.setText("Guardado cancelado.");
            updateSummary();
            return;
        }
        final Uri out = data.getData();
        final String json = pendingJson;
        final int total = pendingTotal;
        final int newCount = pendingNew;
        final boolean markNew = pendingMarkNew;
        final String identityLabel = pendingIdentityLabel;
        pendingJson = null;
        statusText.setText("Guardando backup remix...");
        executor.execute(new Runnable() {
            @Override public void run() {
                try {
                    OutputStream os = getContentResolver().openOutputStream(out, "wt");
                    if (os == null) throw new Exception("no se pudo abrir el destino");
                    try {
                        os.write(json.getBytes(StandardCharsets.UTF_8));
                        os.flush();
                    } finally {
                        os.close();
                    }
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            statusText.setText("Backup remix guardado: " + total
                                + " criaturas · " + newCount + " nuevas para la identidad"
                                + (markNew ? " (marcadas como pending)"
                                           : " (no marcadas como pending)")
                                + ".\nIdentidad: " + identityLabel
                                + "\nArchivo: " + out);
                            Toast.makeText(RemixActivity.this,
                                "Backup remix guardado (" + total + " criaturas)",
                                Toast.LENGTH_LONG).show();
                            updateSummary();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            statusText.setText("Error al guardar: " + e.getMessage());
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
        executor.shutdownNow();
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
