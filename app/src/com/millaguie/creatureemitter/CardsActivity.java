package com.millaguie.creatureemitter;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.nfc.NfcAdapter;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Screen 3: physical NTAG216 cards — scan (auto-save with signature) and duplicate. */
public class CardsActivity extends Activity {
    public static final String EXTRA_START_SCAN = "start_scan";

    private AppState state;
    private CardScanController scanController;
    private ChameleonUsbController chameleonUsb;
    private Button chameleonBtn;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private boolean startScanOnResume = false;
    private boolean nfcPrompted = false;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private AlertDialog infoDialog;

    private ImageView spriteView;
    private TextView nameText;
    private TextView metaText;
    private TextView hintText;
    private Button scanBtn;
    private Button duplicateBtn;
    private Button chooseBtn;

    private final CardScanController.Listener scanListener = new CardScanController.Listener() {
        @Override public void onCardScanned(final CreatureEntry entry, boolean hasSignature) {
            executor.execute(new Runnable() {
                @Override public void run() {
                    state.addScannedCard(getApplicationContext(), entry);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            state.selectCreature(entry.id);
                            refreshUi();
                            showScanInfoBriefly(entry);
                        }
                    });
                }
            });
        }

        @Override public void onDuplicateWritten(String name, boolean hasSignature) {
            refreshUi();
            new AlertDialog.Builder(CardsActivity.this)
                .setTitle("Duplicado completo escrito")
                .setMessage("Se escribió y verificó la tarjeta de «" + name + "»"
                    + " (888 bytes, firma " + (hasSignature ? "incluida" : "sin firma") + ").")
                .setPositiveButton("OK", null)
                .show();
        }

        @Override public void onBackupReceived(JSONObject root, int sessionCode) {
            // Receiving backups belongs to BackupActivity.
        }

        @Override public void onError(String message) {
            refreshUi();
            new AlertDialog.Builder(CardsActivity.this)
                .setTitle("Error NFC")
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        state = AppState.get();
        state.ensureLoaded(getApplicationContext());
        scanController = new CardScanController(this, scanListener);
        chameleonUsb = new ChameleonUsbController(this, new ChameleonUsbController.Listener() {
            @Override public void onChameleonSuccess(int slot, String creatureName) {
                new AlertDialog.Builder(CardsActivity.this)
                    .setTitle("Chameleon cargado")
                    .setMessage("«" + creatureName + "» cargada en el slot " + slot
                        + " como NTAG216.\n\nAcerca el Chameleon al badge en Read Card.")
                    .setPositiveButton("OK", null)
                    .show();
            }

            @Override public void onChameleonSlots(List<ChameleonUsbController.SlotInfo> slots) {
                showChameleonSlots(slots);
            }

            @Override public void onChameleonError(String message) {
                new AlertDialog.Builder(CardsActivity.this)
                    .setTitle("Error Chameleon")
                    .setMessage(message)
                    .setPositiveButton("OK", null)
                    .show();
            }
        });
        setContentView(buildUi());
        if (savedInstanceState == null && getIntent() != null
            && getIntent().getBooleanExtra(EXTRA_START_SCAN, false)) {
            startScanOnResume = true;
            getIntent().removeExtra(EXTRA_START_SCAN);
        }
        refreshUi();
    }

    private View buildUi() {
        LinearLayout root = UiChrome.root(this);
        UiChrome.addHeader(this, root, "Tarjetas físicas",
            "Escanea una tarjeta real o escribe un duplicado completo en una NTAG216");

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.HORIZONTAL);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setPadding(dp(10), dp(10), dp(10), dp(10));
        panel.setBackgroundColor(Color.parseColor("#EEF2F7"));

        spriteView = new ImageView(this);
        int size = dp(76);
        LinearLayout.LayoutParams imgLp = new LinearLayout.LayoutParams(size, size);
        imgLp.setMargins(0, 0, dp(12), 0);
        spriteView.setLayoutParams(imgLp);
        spriteView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        spriteView.setBackgroundColor(Color.WHITE);
        spriteView.setPadding(dp(2), dp(2), dp(2), dp(2));
        panel.addView(spriteView);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nameText = new TextView(this);
        nameText.setTextSize(18);
        nameText.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        nameText.setTextColor(Color.parseColor("#111111"));
        metaText = new TextView(this);
        metaText.setTextSize(12);
        metaText.setTextColor(Color.parseColor("#444444"));
        metaText.setPadding(0, dp(2), 0, 0);
        texts.addView(nameText);
        texts.addView(metaText);
        panel.addView(texts);
        root.addView(panel);

        chooseBtn = new Button(this);
        chooseBtn.setText("Elegir criatura en Emitir");
        chooseBtn.setAllCaps(false);
        chooseBtn.setTextSize(13);
        chooseBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(CardsActivity.this, EmitActivity.class));
            }
        });
        root.addView(chooseBtn, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scanBtn = new Button(this);
        scanBtn.setText("Escanear tarjeta");
        scanBtn.setAllCaps(false);
        scanBtn.setTextSize(16);
        scanBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (scanController != null) scanController.startScan();
            }
        });
        LinearLayout.LayoutParams scanLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scanLp.setMargins(0, dp(10), 0, dp(4));
        root.addView(scanBtn, scanLp);

        duplicateBtn = new Button(this);
        duplicateBtn.setText("Duplicar tarjeta en NTAG216");
        duplicateBtn.setAllCaps(false);
        duplicateBtn.setTextSize(16);
        duplicateBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (scanController != null) {
                    scanController.startWrite(state.getSelectedCreature());
                }
            }
        });
        root.addView(duplicateBtn, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        chameleonBtn = new Button(this);
        chameleonBtn.setText("Enviar a Chameleon (USB OTG)");
        chameleonBtn.setAllCaps(false);
        chameleonBtn.setTextSize(16);
        chameleonBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { chooseChameleonSlot(); }
        });
        LinearLayout.LayoutParams chamLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chamLp.setMargins(0, dp(6), 0, 0);
        root.addView(chameleonBtn, chamLp);

        hintText = new TextView(this);
        hintText.setTextSize(12);
        hintText.setTextColor(Color.parseColor("#555555"));
        hintText.setPadding(0, dp(12), 0, 0);
        hintText.setText("Escanear lee los 888 bytes de memoria de la tarjeta original, "
            + "comprueba la firma ECDSA P-192 (válida/inválida/sin firma), la guarda siempre "
            + "automáticamente en el almacén local con su firma incluida y muestra la "
            + "información durante 4 segundos.\n\nDuplicar escribe esos 888 bytes "
            + "(con la firma si la tiene) en una NTAG216 virgen NDEF (CC E1 10 6D/6F 00) y "
            + "verifica la lectura.\n\nEl badge lee NTAG216 físicas; no puede leer la "
            + "emulación HCE Type 4 del móvil.");
        root.addView(hintText);
        return root;
    }

    private void chooseChameleonSlot() {
        if (state.getSelectedCreature() == null) {
            Toast.makeText(this, "Selecciona una criatura primero", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this, "Leyendo slots del Chameleon...", Toast.LENGTH_SHORT).show();
        if (chameleonUsb != null) chameleonUsb.listSlots();
    }

    private void showChameleonSlots(final List<ChameleonUsbController.SlotInfo> slots) {
        final CreatureEntry selected = state.getSelectedCreature();
        if (selected == null) return;
        String[] labels = new String[slots.size()];
        for (int i = 0; i < slots.size(); i++) labels[i] = slots.get(i).label();
        new AlertDialog.Builder(this)
            .setTitle("Elige slot del Chameleon")
            .setItems(labels, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    final ChameleonUsbController.SlotInfo slot = slots.get(which);
                    if (slot.hasHfContent()) {
                        new AlertDialog.Builder(CardsActivity.this)
                            .setTitle("Reemplazar slot " + slot.slot + "?")
                            .setMessage(slot.label() + "\n\nSe reemplazará su contenido por «"
                                + selected.displayName() + "» como NTAG216.")
                            .setPositiveButton("Reemplazar", new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface d, int w) {
                                    if (chameleonUsb != null) {
                                        chameleonUsb.upload(selected, slot.slot);
                                    }
                                }
                            })
                            .setNegativeButton("Cancelar", null)
                            .show();
                    } else if (chameleonUsb != null) {
                        chameleonUsb.upload(selected, slot.slot);
                    }
                }
            })
            .setNegativeButton("Cancelar", null)
            .show();
    }

    private void refreshUi() {
        CreatureEntry selected = state.getSelectedCreature();
        if (selected == null) {
            spriteView.setImageDrawable(null);
            nameText.setText("Ninguna criatura seleccionada");
            metaText.setText("Elige una en Emitir o escanea una tarjeta");
            duplicateBtn.setEnabled(false);
            chameleonBtn.setEnabled(false);
        } else {
            spriteView.setImageBitmap(selected.getSpriteBitmap());
            nameText.setText(selected.displayName() + " (" + selected.id + ")");
            metaText.setText(selected.typeName + " · Evento " + selected.eventIdHex
                + " · " + selected.signatureLabel()
                + (state.isLocal(selected.id) ? " · EN ALMACÉN LOCAL" : ""));
            duplicateBtn.setEnabled(true);
            chameleonBtn.setEnabled(true);
        }
    }

    private void showScanInfoBriefly(final CreatureEntry entry) {
        if (infoDialog != null) {
            try { infoDialog.dismiss(); } catch (Exception ignored) {}
            infoDialog = null;
        }
        String message = "Nombre: " + entry.displayName()
            + "\nID: " + entry.id + " · Tipo: " + entry.typeName
            + " · Evento: " + entry.eventIdHex
            + "\nTraits: " + entry.trait1 + " / " + entry.trait2 + " / " + entry.trait3
            + "\nFirma: " + entry.signatureLabel()
            + "\n\nGuardada automáticamente en el almacén local.";
        final AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("Tarjeta leída")
            .setMessage(message)
            .setPositiveButton("Cerrar", null)
            .create();
        infoDialog = dialog;
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface d) {
                if (infoDialog == dialog) infoDialog = null;
            }
        });
        dialog.show();
        mainHandler.postDelayed(new Runnable() {
            @Override public void run() {
                if (infoDialog == dialog) {
                    infoDialog = null;
                    try { dialog.dismiss(); } catch (Exception ignored) {}
                }
            }
        }, 4000);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.getBooleanExtra(EXTRA_START_SCAN, false)) {
            intent.removeExtra(EXTRA_START_SCAN);
            startScanOnResume = true;
            nfcPrompted = false;
            maybeStartPendingScan();
            return;
        }
        if (scanController != null) scanController.onNewIntent(intent);
    }

    private void maybeStartPendingScan() {
        NfcAdapter adapter = NfcAdapter.getDefaultAdapter(this);
        if (adapter != null && adapter.isEnabled()) {
            startScanOnResume = false;
            if (scanController != null) scanController.startScan();
        } else if (!nfcPrompted) {
            nfcPrompted = true;
            Toast.makeText(this, "Activa NFC para escanear la tarjeta", Toast.LENGTH_SHORT).show();
            try { startActivity(new Intent(Settings.ACTION_NFC_SETTINGS)); } catch (Exception ignored) {}
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshUi();
        if (startScanOnResume) maybeStartPendingScan();
    }

    @Override
    protected void onPause() {
        if (infoDialog != null) {
            try { infoDialog.dismiss(); } catch (Exception ignored) {}
            infoDialog = null;
        }
        if (scanController != null) scanController.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        if (scanController != null) scanController.onDestroy();
        if (chameleonUsb != null) chameleonUsb.onDestroy();
        executor.shutdownNow();
        super.onDestroy();
    }

    private int dp(int value) {
        return UiChrome.dp(this, value);
    }
}
