package com.millaguie.creatureemitter;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.nfc.NfcAdapter;
import android.os.Build;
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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Screen 3: physical NTAG216 cards — scan (auto-save with signature) and duplicate. */
public class CardsActivity extends Activity {
    public static final String EXTRA_START_SCAN = "start_scan";

    private AppState state;
    private CardScanController scanController;
    private ChameleonUsbController chameleonUsb;
    private ChameleonBleController chameleonBle;
    private Button chameleonBtn;
    private Button chameleonBleBtn;
    private boolean chameleonUseBle = false;
    private int pendingBleAction = 0;
    private static final int REQ_BLE = 501;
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
                    final boolean saved = state.addScannedCard(getApplicationContext(), entry);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            state.selectCreature(entry.id);
                            refreshUi();
                            showScanInfoBriefly(entry, saved);
                        }
                    });
                }
            });
        }

        @Override public void onDuplicateWritten(String name, boolean hasSignature) {
            refreshUi();
            new AlertDialog.Builder(CardsActivity.this)
                .setTitle(I18n.s("Duplicado completo escrito"))
                .setMessage(I18n.s("Se escribió y verificó la tarjeta de «") + name + "»"
                    + I18n.s(" (888 bytes, firma ") + (hasSignature ? I18n.s("incluida") : I18n.s("sin firma")) + ").")
                .setPositiveButton(I18n.s("OK"), null)
                .show();
        }

        @Override public void onBackupReceived(JSONObject root, int sessionCode) {
            // Receiving backups belongs to BackupActivity.
        }

        @Override public void onError(String message) {
            refreshUi();
            new AlertDialog.Builder(CardsActivity.this)
                .setTitle(I18n.s("Error NFC"))
                .setMessage(message)
                .setPositiveButton(I18n.s("OK"), null)
                .show();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        state = AppState.get();
        scanController = new CardScanController(this, scanListener);
        ChameleonUsbController.Listener usbListener = new ChameleonUsbController.Listener() {
            @Override public void onChameleonSuccess(int slot, String creatureName) {
                showChameleonSuccess(slot, creatureName);
            }

            @Override public void onChameleonSlots(List<ChameleonUsbController.SlotInfo> slots) {
                showChameleonSlots(slots);
            }

            @Override public void onChameleonError(String message) {
                showChameleonError(message);
            }
        };
        chameleonUsb = new ChameleonUsbController(this, usbListener);
        chameleonBle = new ChameleonBleController(this, new ChameleonBleController.Listener() {
            @Override public void onChameleonSuccess(int slot, String creatureName) {
                showChameleonSuccess(slot, creatureName);
            }

            @Override public void onChameleonSlots(List<ChameleonUsbController.SlotInfo> slots) {
                showChameleonSlots(slots);
            }

            @Override public void onChameleonBleDevice(String name, String address) {
                new AlertDialog.Builder(CardsActivity.this)
                    .setTitle(I18n.s("¿Conectar con este Chameleon?"))
                    .setMessage(I18n.s("Dispositivo Bluetooth: ") + name
                        + (address == null || address.isEmpty() ? "" : "\n" + address))
                    .setPositiveButton(I18n.s("Conectar"), new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface dialog, int which) {
                            if (chameleonBle != null) chameleonBle.approveDevice(true);
                        }
                    })
                    .setNegativeButton(I18n.s("Cancelar"), new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface dialog, int which) {
                            if (chameleonBle != null) chameleonBle.approveDevice(false);
                        }
                    })
                    .setOnCancelListener(new DialogInterface.OnCancelListener() {
                        @Override public void onCancel(DialogInterface dialog) {
                            if (chameleonBle != null) chameleonBle.approveDevice(false);
                        }
                    })
                    .show();
            }

            @Override public void onChameleonError(String message) {
                showChameleonError(message);
            }
        });
        setContentView(buildUi());
        if (savedInstanceState == null && getIntent() != null
            && getIntent().getBooleanExtra(EXTRA_START_SCAN, false)) {
            startScanOnResume = true;
            getIntent().removeExtra(EXTRA_START_SCAN);
        }
        refreshUi();
        state.ensureLoadedAsync(getApplicationContext(), new Runnable() {
            @Override public void run() {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (!isFinishing() && !isDestroyed()) refreshUi();
                    }
                });
            }
        });
    }

    private View buildUi() {
        LinearLayout root = UiChrome.root(this);
        UiChrome.addHeader(this, root, I18n.s("Tarjetas físicas"),
            I18n.s("Escanea una tarjeta real o escribe un duplicado completo en una NTAG216"));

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
        chooseBtn.setText(I18n.s("Elegir criatura en Emitir"));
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
        scanBtn.setText(I18n.s("Escanear tarjeta"));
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
        duplicateBtn.setText(I18n.s("Duplicar tarjeta en NTAG216"));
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
        chameleonBtn.setText(I18n.s("Enviar a Chameleon (USB OTG)"));
        chameleonBtn.setAllCaps(false);
        chameleonBtn.setTextSize(16);
        chameleonBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { chooseChameleonSlot(false); }
        });
        LinearLayout.LayoutParams chamLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chamLp.setMargins(0, dp(6), 0, 0);
        root.addView(chameleonBtn, chamLp);

        chameleonBleBtn = new Button(this);
        chameleonBleBtn.setText(I18n.s("Enviar a Chameleon (Bluetooth)"));
        chameleonBleBtn.setAllCaps(false);
        chameleonBleBtn.setTextSize(16);
        chameleonBleBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { chooseChameleonSlot(true); }
        });
        LinearLayout.LayoutParams bleLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bleLp.setMargins(0, dp(6), 0, 0);
        root.addView(chameleonBleBtn, bleLp);

        hintText = new TextView(this);
        hintText.setTextSize(12);
        hintText.setTextColor(Color.parseColor("#555555"));
        hintText.setPadding(0, dp(12), 0, 0);
        hintText.setText(I18n.s("Escanear lee los 888 bytes de memoria de la tarjeta original, ")
            + I18n.s("comprueba la firma ECDSA P-192 (válida/inválida/sin firma), la guarda siempre ")
            + I18n.s("automáticamente en el almacén local con su firma incluida y muestra la ")
            + I18n.s("información durante 4 segundos.\n\nDuplicar escribe esos 888 bytes ")
            + I18n.s("(con la firma si la tiene) en una NTAG216 virgen NDEF (CC E1 10 6D/6F 00) y ")
            + I18n.s("verifica la lectura.\n\nEl badge lee NTAG216 físicas; no puede leer la ")
            + I18n.s("emulación HCE Type 4 del móvil."));
        root.addView(hintText);
        return root;
    }

    private void showChameleonSuccess(int slot, String creatureName) {
        if (isFinishing() || isDestroyed()) return;
        new AlertDialog.Builder(this)
            .setTitle(I18n.s("Chameleon cargado"))
            .setMessage("«" + creatureName + I18n.s("» cargada en el slot ") + slot
                + I18n.s(" como NTAG216.\n\nAcerca el Chameleon al badge en Read Card."))
            .setPositiveButton(I18n.s("OK"), null)
            .show();
    }

    private void showChameleonError(String message) {
        if (isFinishing() || isDestroyed()) return;
        new AlertDialog.Builder(this)
            .setTitle(I18n.s("Error Chameleon"))
            .setMessage(message)
            .setPositiveButton(I18n.s("OK"), null)
            .show();
    }

    private void chooseChameleonSlot(boolean useBle) {
        chameleonUseBle = useBle;
        if (state.getSelectedCreature() == null) {
            Toast.makeText(this, I18n.s("Selecciona una criatura primero"), Toast.LENGTH_SHORT).show();
            return;
        }
        if (useBle) {
            if (!getPackageManager().hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) {
                Toast.makeText(this, I18n.s("Este dispositivo no tiene Bluetooth LE"),
                    Toast.LENGTH_SHORT).show();
                return;
            }
            BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter adapter = bm != null ? bm.getAdapter() : null;
            if (adapter == null) {
                Toast.makeText(this, I18n.s("Este dispositivo no tiene Bluetooth LE"),
                    Toast.LENGTH_SHORT).show();
                return;
            }
            List<String> missing = new ArrayList<>();
            if (Build.VERSION.SDK_INT >= 31) {
                if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)
                        != PackageManager.PERMISSION_GRANTED) {
                    missing.add(Manifest.permission.BLUETOOTH_SCAN);
                }
                if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                        != PackageManager.PERMISSION_GRANTED) {
                    missing.add(Manifest.permission.BLUETOOTH_CONNECT);
                }
            } else {
                if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                        != PackageManager.PERMISSION_GRANTED) {
                    missing.add(Manifest.permission.ACCESS_FINE_LOCATION);
                }
            }
            if (!missing.isEmpty()) {
                pendingBleAction = 1;
                requestPermissions(missing.toArray(new String[0]), REQ_BLE);
                return;
            }
            if (!adapter.isEnabled()) {
                Toast.makeText(this, I18n.s("Activa Bluetooth para usar el Chameleon"),
                    Toast.LENGTH_SHORT).show();
                return;
            }
            Toast.makeText(this, I18n.s("Leyendo slots del Chameleon..."), Toast.LENGTH_SHORT).show();
            if (chameleonBle != null) chameleonBle.listSlots();
            return;
        }
        Toast.makeText(this, I18n.s("Leyendo slots del Chameleon..."), Toast.LENGTH_SHORT).show();
        if (chameleonUsb != null) chameleonUsb.listSlots();
    }

    private void uploadChameleon(CreatureEntry selected, int slot) {
        if (chameleonUseBle) {
            if (chameleonBle != null) chameleonBle.upload(selected, slot);
        } else if (chameleonUsb != null) {
            chameleonUsb.upload(selected, slot);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_BLE) return;
        boolean granted = grantResults.length > 0;
        for (int r : grantResults) {
            if (r != PackageManager.PERMISSION_GRANTED) { granted = false; break; }
        }
        if (!granted) {
            new AlertDialog.Builder(this)
                .setTitle(I18n.s("Error Chameleon"))
                .setMessage(I18n.s("Permiso Bluetooth denegado"))
                .setPositiveButton(I18n.s("OK"), null)
                .show();
            return;
        }
        if (pendingBleAction == 1 && chameleonBle != null) {
            pendingBleAction = 0;
            Toast.makeText(this, I18n.s("Leyendo slots del Chameleon..."), Toast.LENGTH_SHORT).show();
            chameleonBle.listSlots();
        }
    }

    private void showChameleonSlots(final List<ChameleonUsbController.SlotInfo> slots) {
        if (isFinishing() || isDestroyed()) return;
        final CreatureEntry selected = state.getSelectedCreature();
        if (selected == null) return;
        String[] labels = new String[slots.size()];
        for (int i = 0; i < slots.size(); i++) labels[i] = slots.get(i).label();
        new AlertDialog.Builder(this)
            .setTitle(I18n.s("Elige slot del Chameleon"))
            .setItems(labels, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    final ChameleonUsbController.SlotInfo slot = slots.get(which);
                    if (slot.hasAnyContent()) {
                        new AlertDialog.Builder(CardsActivity.this)
                            .setTitle(I18n.s("Reemplazar slot ") + slot.slot + "?")
                            .setMessage(slot.label() + I18n.s("\n\nSe reemplazará su contenido por «")
                                + selected.displayName() + I18n.s("» como NTAG216."))
                            .setPositiveButton(I18n.s("Reemplazar"), new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface d, int w) {
                                    uploadChameleon(selected, slot.slot);
                                }
                            })
                            .setNegativeButton(I18n.s("Cancelar"), null)
                            .show();
                    } else {
                        uploadChameleon(selected, slot.slot);
                    }
                }
            })
            .setNegativeButton(I18n.s("Cancelar"), null)
            .show();
    }

    private void refreshUi() {
        CreatureEntry selected = state.getSelectedCreature();
        if (selected == null) {
            spriteView.setImageDrawable(null);
            nameText.setText(I18n.s("Ninguna criatura seleccionada"));
            metaText.setText(I18n.s("Elige una en Emitir o escanea una tarjeta"));
            duplicateBtn.setEnabled(false);
            chameleonBtn.setEnabled(false);
            chameleonBleBtn.setEnabled(false);
        } else {
            spriteView.setImageBitmap(selected.getSpriteBitmap());
            nameText.setText(selected.displayName() + " (" + selected.id + ")");
            metaText.setText(selected.typeName + I18n.s(" · Evento ") + selected.eventIdHex
                + " · " + selected.signatureLabel()
                + (state.isLocal(selected.id) ? I18n.s(" · EN ALMACÉN LOCAL") : ""));
            duplicateBtn.setEnabled(true);
            chameleonBtn.setEnabled(true);
            chameleonBleBtn.setEnabled(true);
        }
    }

    private void showScanInfoBriefly(final CreatureEntry entry, boolean saved) {
        if (isFinishing() || isDestroyed()) return;
        if (infoDialog != null) {
            try { infoDialog.dismiss(); } catch (Exception ignored) {}
            infoDialog = null;
        }
        String message = I18n.s("Nombre: ") + entry.displayName()
            + I18n.s("\nID: ") + entry.id + I18n.s(" · Tipo: ") + entry.typeName
            + I18n.s(" · Evento: ") + entry.eventIdHex
            + I18n.s("\nTraits: ") + entry.trait1 + " / " + entry.trait2 + " / " + entry.trait3
            + I18n.s("\nFirma: ") + entry.signatureLabel()
            + (saved ? I18n.s("\n\nGuardada automáticamente en el almacén local.")
                     : I18n.s("\n\nNo se pudo guardar en el almacén local."));
        final AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle(I18n.s("Tarjeta leída"))
            .setMessage(message)
            .setPositiveButton(I18n.s("Cerrar"), null)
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
            Toast.makeText(this, I18n.s("Activa NFC para escanear la tarjeta"), Toast.LENGTH_SHORT).show();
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
        if (chameleonBle != null) chameleonBle.onDestroy();
        executor.shutdownNow();
        super.onDestroy();
    }

    private int dp(int value) {
        return UiChrome.dp(this, value);
    }
}
