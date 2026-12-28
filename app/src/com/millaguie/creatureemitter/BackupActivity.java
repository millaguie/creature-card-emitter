package com.millaguie.creatureemitter;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.nfc.NfcAdapter;
import android.nfc.cardemulation.CardEmulation;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Screen 4: open backups, create remixes, send/receive backups over NFC. */
public class BackupActivity extends Activity {
    public static final String EXTRA_START_SEND = "start_send";
    public static final String EXTRA_START_RECEIVE = "start_receive";
    private static final int REQ_SYSTEM_PICKER = 1001;

    private boolean startSendOnResume = false;
    private boolean startReceiveOnResume = false;
    private boolean nfcPrompted = false;
    private int sendGeneration = 0;
    private AppState state;
    private NfcAdapter nfcAdapter;
    private CardScanController scanController;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private Button openBtn;
    private Button sendBtn;
    private Button receiveBtn;
    private TextView statusText;
    private TextView backupsText;
    private boolean waitingForStoragePermission = false;
    private boolean sendingBackup = false;
    private AlertDialog sendBackupDialog;

    private final CardScanController.Listener scanListener = new CardScanController.Listener() {
        @Override public void onCardScanned(CreatureEntry entry, boolean hasSignature) {
            // Not used in this screen.
        }

        @Override public void onDuplicateWritten(String name, boolean hasSignature) {
            // Not used in this screen.
        }

        @Override public void onBackupReceived(final JSONObject root, final int sessionCode) {
            JSONObject creatures = root.optJSONObject("creatures");
            int count = creatures != null ? creatures.length() : 0;
            JSONObject player = root.optJSONObject("player");
            String identity = I18n.s("Ninguno");
            if (player != null) {
                String username = player.optString("username", "");
                String pid = player.optString("player_id", "");
                identity = !username.isEmpty() ? username : (!pid.isEmpty() ? pid : I18n.s("Ninguno"));
            }
            new AlertDialog.Builder(BackupActivity.this)
                .setTitle(I18n.s("Backup recibido"))
                .setMessage(I18n.s("Código de sesión verificado.")
                    + I18n.s("\n\nCriaturas: ") + count
                    + I18n.s("\nIdentidad: ") + identity
                    + I18n.s("\n\n¿Guardar el backup en Descargas y cargarlo?"))
                .setPositiveButton(I18n.s("Guardar"), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        statusText.setText(I18n.s("Guardando backup recibido..."));
                        executor.execute(new Runnable() {
                            @Override public void run() {
                                try {
                                    final LoadedBackup backup = state.addReceivedBackup(
                                        getApplicationContext(), root);
                                    runOnUiThread(new Runnable() {
                                        @Override public void run() {
                                            if (isFinishing() || isDestroyed()) return;
                                            refreshUi();
                                            new AlertDialog.Builder(BackupActivity.this)
                                                .setTitle(I18n.s("Backup guardado"))
                                                .setMessage(I18n.s("Archivo: ") + backup.name
                                                    + I18n.s("\nCriaturas: ") + backup.creatures.length())
                                                .setPositiveButton(I18n.s("OK"), null)
                                                .show();
                                        }
                                    });
                                } catch (final Exception e) {
                                    runOnUiThread(new Runnable() {
                                        @Override public void run() {
                                            if (!isFinishing() && !isDestroyed()) {
                                                onError(I18n.s("No se pudo guardar el backup recibido: ") + err(e));
                                            }
                                        }
                                    });
                                }
                            }
                        });
                    }
                })
                .setNegativeButton(I18n.s("Descartar"), null)
                .setCancelable(false)
                .show();
        }

        @Override public void onError(String message) {
            if (isFinishing() || isDestroyed()) return;
            refreshUi();
            new AlertDialog.Builder(BackupActivity.this)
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
        nfcAdapter = NfcAdapter.getDefaultAdapter(this);
        scanController = new CardScanController(this, scanListener);
        setContentView(buildUi());
        if (savedInstanceState == null && getIntent() != null) {
            if (getIntent().getBooleanExtra(EXTRA_START_SEND, false)) startSendOnResume = true;
            if (getIntent().getBooleanExtra(EXTRA_START_RECEIVE, false)) startReceiveOnResume = true;
            getIntent().removeExtra(EXTRA_START_SEND);
            getIntent().removeExtra(EXTRA_START_RECEIVE);
        }
        refreshUi();
        state.ensureLoadedAsync(getApplicationContext(), new Runnable() {
            @Override public void run() {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        refreshUi();
                        if (state.isLoaded()) {
                            if (startSendOnResume) {
                                startSendOnResume = false;
                                showSendBackupChooser();
                            } else if (startReceiveOnResume) {
                                maybeStartPendingReceive();
                            }
                        }
                    }
                });
            }
        });
    }

    private View buildUi() {
        LinearLayout root = UiChrome.root(this);
        UiChrome.addHeader(this, root, I18n.s("Backups y transferencia"),
            I18n.s("Abre .journal, crea un remix o pasa un backup por NFC"));

        statusText = new TextView(this);
        statusText.setTextSize(13);
        statusText.setTextColor(Color.parseColor("#444444"));
        statusText.setPadding(0, 0, 0, dp(6));
        root.addView(statusText);

        LinearLayout firstRow = new LinearLayout(this);
        firstRow.setOrientation(LinearLayout.HORIZONTAL);
        openBtn = new Button(this);
        openBtn.setText(I18n.s("Abrir backups"));
        openBtn.setAllCaps(false);
        openBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openBackups(); }
        });
        firstRow.addView(openBtn, new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button remixBtn = new Button(this);
        remixBtn.setText(I18n.s("Crear backup remix"));
        remixBtn.setAllCaps(false);
        remixBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(BackupActivity.this, RemixActivity.class));
            }
        });
        LinearLayout.LayoutParams remixLp = new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        remixLp.setMargins(dp(8), 0, 0, 0);
        firstRow.addView(remixBtn, remixLp);
        root.addView(firstRow);

        LinearLayout transferRow = new LinearLayout(this);
        transferRow.setOrientation(LinearLayout.HORIZONTAL);
        transferRow.setPadding(0, dp(4), 0, dp(4));
        sendBtn = new Button(this);
        sendBtn.setText(I18n.s("Enviar backup NFC"));
        sendBtn.setAllCaps(false);
        sendBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showSendBackupChooser(); }
        });
        transferRow.addView(sendBtn, new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        receiveBtn = new Button(this);
        receiveBtn.setText(I18n.s("Recibir backup NFC"));
        receiveBtn.setAllCaps(false);
        receiveBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { promptReceiveCode(); }
        });
        LinearLayout.LayoutParams recvLp = new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        recvLp.setMargins(dp(8), 0, 0, 0);
        transferRow.addView(receiveBtn, recvLp);
        root.addView(transferRow);

        backupsText = new TextView(this);
        backupsText.setTextSize(13);
        backupsText.setTextColor(Color.parseColor("#222222"));
        backupsText.setPadding(0, dp(6), 0, dp(8));
        root.addView(backupsText);

        TextView info = new TextView(this);
        info.setTextSize(12);
        info.setTextColor(Color.parseColor("#555555"));
        info.setText(I18n.s("Abrir backups lee los .journal de Descargas y también permite elegir ")
            + I18n.s("otro archivo. Importar un backup en Creature Journal reemplaza todo el journal.\n\n")
            + I18n.s("Enviar backup transmite el backup elegido (comprimido y con CRC32) por NFC a otro ")
            + I18n.s("Creature Emitter que esté en «Recibir backup NFC». Recibir guarda el archivo en ")
            + I18n.s("Descargas como creature_journal_nfc_*.journal y lo carga en la app.\n\n")
            + I18n.s("Los backups exportados no incluyen la firma; las tarjetas escaneadas sí."));
        root.addView(info);
        return root;
    }

    private void refreshUi() {
        statusText.setText(I18n.s("Backups cargados: ") + state.backupCount()
            + I18n.s(" · Criaturas: ") + state.creatureCount()
            + I18n.s(" · Almacén local: ") + state.localCount());
        StringBuilder sb = new StringBuilder();
        List<LoadedBackup> snapshot = state.getBackupsSnapshot();
        if (snapshot.isEmpty()) {
            sb.append(I18n.s("No hay backups cargados."));
        } else {
            sb.append(I18n.s("Backups cargados:\n"));
            for (LoadedBackup b : snapshot) {
                sb.append("• ").append(b.name).append(" (").append(b.creatures.length())
                    .append(I18n.s(" criaturas)\n"));
            }
        }
        backupsText.setText(sb.toString().trim());
    }

    // ---------- Open backups (file picker + permission) ----------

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
            .setTitle(I18n.s("Acceso a Descargas"))
            .setMessage(I18n.s("Para abrir directamente la carpeta de backups y mostrar solo archivos ")
                + I18n.s(".journal/.json, concede a la app acceso a todos los archivos. Solo se usa para ")
                + I18n.s("leer Descargas; la app no tiene permiso de Internet."))
            .setPositiveButton(I18n.s("Conceder"), new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    waitingForStoragePermission = true;
                    try {
                        startActivity(new Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:" + getPackageName())));
                    } catch (Exception e) {
                        try {
                            startActivity(new Intent(
                                Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                        } catch (Exception e2) {
                            waitingForStoragePermission = false;
                            Toast.makeText(BackupActivity.this,
                                I18n.s("No se pudo abrir los ajustes de acceso a archivos: ") + e2,
                                Toast.LENGTH_LONG).show();
                        }
                    }
                }
            })
            .setNeutralButton(I18n.s("Selector del sistema"), new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    launchSystemPicker();
                }
            })
            .setNegativeButton(I18n.s("Cancelar"), null)
            .show();
    }

    private static final class BackupFile {
        final String name;
        final Uri uri;
        final String label;
        BackupFile(String name, Uri uri, String label) {
            this.name = name; this.uri = uri; this.label = label;
        }
    }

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
                found.add(new BackupFile(name, Uri.fromFile(f), label));
            }
        }
        final List<BackupFile> files = found;
        Collections.sort(files, new Comparator<BackupFile>() {
            @Override public int compare(BackupFile a, BackupFile b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        if (files.isEmpty()) {
            new AlertDialog.Builder(this)
                .setTitle(I18n.s("Sin backups compatibles"))
                .setMessage(I18n.s("No hay archivos .journal ni .json en:\n") + dir.getAbsolutePath()
                    + I18n.s("\n\nPuedes buscar en otra carpeta con el selector del sistema."))
                .setPositiveButton(I18n.s("Selector del sistema"), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        launchSystemPicker();
                    }
                })
                .setNegativeButton(I18n.s("Cancelar"), null)
                .show();
            return;
        }
        final String[] labels = new String[files.size()];
        for (int i = 0; i < files.size(); i++) labels[i] = files.get(i).label;
        final boolean[] checked = new boolean[files.size()];
        new AlertDialog.Builder(this)
            .setTitle(I18n.s("Backups en Descargas (.journal / .json)"))
            .setMultiChoiceItems(labels, checked, new DialogInterface.OnMultiChoiceClickListener() {
                @Override public void onClick(DialogInterface dialog, int which, boolean isChecked) {
                    checked[which] = isChecked;
                }
            })
            .setPositiveButton(I18n.s("Cargar"), new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    List<Uri> selected = new ArrayList<>();
                    for (int i = 0; i < files.size(); i++) {
                        if (checked[i]) selected.add(files.get(i).uri);
                    }
                    if (selected.isEmpty()) {
                        Toast.makeText(BackupActivity.this,
                            I18n.s("Selecciona al menos un backup"), Toast.LENGTH_SHORT).show();
                    } else {
                        loadUriList(selected);
                    }
                }
            })
            .setNeutralButton(I18n.s("Otro archivo..."), new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    launchSystemPicker();
                }
            })
            .setNegativeButton(I18n.s("Cancelar"), null)
            .show();
    }

    private void launchSystemPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
            "application/json", "application/octet-stream", "text/plain"
        });
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(intent, REQ_SYSTEM_PICKER);
        } catch (Exception e) {
            Toast.makeText(this, I18n.s("No se pudo abrir el selector de archivos: ") + e,
                Toast.LENGTH_LONG).show();
        }
    }

    private void loadUriList(List<Uri> uris) {
        if (uris == null || uris.isEmpty()) return;
        for (Uri u : uris) {
            if (u != null && "content".equals(u.getScheme())) {
                try {
                    getContentResolver().takePersistableUriPermission(
                        u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception ignored) {
                }
            }
        }
        loadBackupUris(uris);
    }

    private void loadBackupUris(final List<Uri> uris) {
        if (uris == null || uris.isEmpty()) return;
        openBtn.setEnabled(false);
        statusText.setText(I18n.s("Cargando backups..."));
        executor.execute(new Runnable() {
            @Override public void run() {
                final List<String> errors = state.loadFromUris(getApplicationContext(), uris);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        openBtn.setEnabled(true);
                        refreshUi();
                        if (errors.isEmpty()) {
                            Toast.makeText(BackupActivity.this,
                                I18n.s("Backups cargados: ") + state.backupCount()
                                    + I18n.s(" · Criaturas: ") + state.creatureCount(),
                                Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(BackupActivity.this,
                                I18n.s("Algún backup no se pudo leer: ") + errors.get(0),
                                Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_SYSTEM_PICKER || resultCode != RESULT_OK || data == null) return;
        List<Uri> selected = new ArrayList<>();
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

    // ---------- NFC backup transfer ----------

    private void showSendBackupChooser() {
        final List<LoadedBackup> sources = state.getSourcesForRemix();
        if (sources.isEmpty()) {
            Toast.makeText(this, I18n.s("No hay backups para enviar"), Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[sources.size()];
        for (int i = 0; i < sources.size(); i++) {
            LoadedBackup b = sources.get(i);
            labels[i] = b.name + " (" + b.creatures.length() + I18n.s(" criaturas)");
        }
        new AlertDialog.Builder(this)
            .setTitle(I18n.s("Elige el backup a enviar"))
            .setItems(labels, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    startSendingBackup(sources.get(which));
                }
            })
            .setNegativeButton(I18n.s("Cancelar"), null)
            .show();
    }

    private void startSendingBackup(final LoadedBackup source) {
        nfcAdapter = NfcAdapter.getDefaultAdapter(this);
        if (nfcAdapter == null || !nfcAdapter.isEnabled()) {
            Toast.makeText(this, I18n.s("Activa NFC para enviar el backup"), Toast.LENGTH_SHORT).show();
            try { startActivity(new Intent(Settings.ACTION_NFC_SETTINGS)); } catch (Exception ignored) {}
            return;
        }
        final String json = source.root.toString();
        final int generation = ++sendGeneration;
        statusText.setText(I18n.s("Comprimiendo backup..."));
        executor.execute(new Runnable() {
            @Override public void run() {
                try {
                    final byte[] compressed = BackupCodec.compress(json);
                    if (compressed.length > 15 * 1024 * 1024) {
                        throw new Exception(I18n.s("Backup demasiado grande para NFC"));
                    }
                    final int crc = BackupCodec.crc32(compressed);
                    final int code = secureSessionCode();
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (generation != sendGeneration || isFinishing() || isDestroyed()) return;
                            refreshUi();
                            BackupHceService.setTransfer(compressed, crc, source.name, code);
                            sendingBackup = true;
                            updatePreferredHceService();
                            showSendingDialog(source.name, compressed.length, code);
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (generation != sendGeneration || isFinishing() || isDestroyed()) return;
                            refreshUi();
                            new AlertDialog.Builder(BackupActivity.this)
                                .setTitle(I18n.s("Error"))
                                .setMessage(I18n.s("No se pudo preparar el backup: ") + err(e))
                                .setPositiveButton(I18n.s("OK"), null)
                                .show();
                        }
                    });
                }
            }
        });
    }

    private static int secureSessionCode() {
        return new SecureRandom().nextInt(1000000);
    }

    private void showSendingDialog(String sourceName, int compressedSize, int code) {
        if (sendBackupDialog != null) {
            try { sendBackupDialog.dismiss(); } catch (Exception ignored) {}
        }
        sendBackupDialog = new AlertDialog.Builder(this)
            .setTitle(I18n.s("Enviando backup por NFC"))
            .setMessage(I18n.s("Backup: ") + sourceName
                + I18n.s("\nComprimido: ") + String.format(Locale.US, "%.1f kB", compressedSize / 1024.0)
                + I18n.s("\nCódigo de sesión: ") + String.format(Locale.US, "%06d", code)
                + I18n.s("\n\nMantén esta pantalla abierta y acerca el otro Creature Emitter en ")
                + I18n.s("«Recibir backup NFC». Confirma que el receptor muestra el mismo código."))
            .setCancelable(false)
            .setPositiveButton(I18n.s("Detener"), new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    stopSendingBackup();
                }
            })
            .show();
    }

    private void stopSendingBackup() {
        sendGeneration++;
        BackupHceService.clearTransfer();
        sendingBackup = false;
        if (sendBackupDialog != null) {
            try { sendBackupDialog.dismiss(); } catch (Exception ignored) {}
            sendBackupDialog = null;
        }
        updatePreferredHceService();
    }

    private void updatePreferredHceService() {
        if (nfcAdapter == null) return;
        try {
            CardEmulation ce = CardEmulation.getInstance(nfcAdapter);
            if (sendingBackup) {
                ce.setPreferredService(this, new ComponentName(this, BackupHceService.class));
            } else {
                ce.unsetPreferredService(this);
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.getBooleanExtra(EXTRA_START_SEND, false)) {
            intent.removeExtra(EXTRA_START_SEND);
            showSendBackupChooser();
            return;
        }
        if (intent != null && intent.getBooleanExtra(EXTRA_START_RECEIVE, false)) {
            intent.removeExtra(EXTRA_START_RECEIVE);
            startReceiveOnResume = true;
            nfcPrompted = false;
            maybeStartPendingReceive();
            return;
        }
        if (scanController != null) scanController.onNewIntent(intent);
    }

    private void maybeStartPendingReceive() {
        NfcAdapter adapter = NfcAdapter.getDefaultAdapter(this);
        if (adapter != null && adapter.isEnabled()) {
            startReceiveOnResume = false;
            promptReceiveCode();
        } else if (!nfcPrompted) {
            nfcPrompted = true;
            Toast.makeText(this, I18n.s("Activa NFC para recibir el backup"), Toast.LENGTH_SHORT).show();
            try { startActivity(new Intent(Settings.ACTION_NFC_SETTINGS)); } catch (Exception ignored) {}
        }
    }

    private void promptReceiveCode() {
        if (isFinishing() || isDestroyed()) return;
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new InputFilter[] { new InputFilter.LengthFilter(6) });
        input.setHint("000000");
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(input, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
            .setTitle(I18n.s("Código de sesión del emisor"))
            .setMessage(I18n.s("Introduce el código de 6 dígitos que muestra el móvil emisor."))
            .setView(box)
            .setPositiveButton(I18n.s("Continuar"), new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface dialog, int which) {
                    String text = input.getText().toString().trim();
                    int code;
                    try {
                        if (text.isEmpty() || text.length() > 6) throw new NumberFormatException();
                        code = Integer.parseInt(text);
                    } catch (Exception e) {
                        Toast.makeText(BackupActivity.this, I18n.s("Código de sesión inválido"),
                            Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (scanController != null) scanController.startReceiveBackup(code);
                }
            })
            .setNegativeButton(I18n.s("Cancelar"), null)
            .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        nfcAdapter = NfcAdapter.getDefaultAdapter(this);
        updatePreferredHceService();
        refreshUi();
        if (startSendOnResume && state.isLoaded()) {
            startSendOnResume = false;
            showSendBackupChooser();
        } else if (startReceiveOnResume && state.isLoaded()) {
            maybeStartPendingReceive();
        }
        if (waitingForStoragePermission) {
            waitingForStoragePermission = false;
            if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) {
                showBackupPicker();
            } else {
                Toast.makeText(this, I18n.s("Permiso de acceso a archivos no concedido"),
                    Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    protected void onPause() {
        sendGeneration++;
        BackupHceService.clearTransfer();
        if (sendingBackup) stopSendingBackup();
        if (scanController != null) scanController.onPause();
        if (nfcAdapter != null) {
            try {
                CardEmulation.getInstance(nfcAdapter).unsetPreferredService(this);
            } catch (Exception ignored) {
            }
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        sendGeneration++;
        BackupHceService.clearTransfer();
        if (sendBackupDialog != null) {
            try { sendBackupDialog.dismiss(); } catch (Exception ignored) {}
            sendBackupDialog = null;
        }
        if (scanController != null) scanController.onDestroy();
        executor.shutdownNow();
        super.onDestroy();
    }

    private static String err(Exception e) {
        return e.getMessage() != null ? e.getMessage() : e.toString();
    }

    private int dp(int value) {
        return UiChrome.dp(this, value);
    }
}
