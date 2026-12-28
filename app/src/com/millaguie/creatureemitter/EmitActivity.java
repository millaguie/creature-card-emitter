package com.millaguie.creatureemitter;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.nfc.NfcAdapter;
import android.nfc.cardemulation.CardEmulation;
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

/** Screen 1: choose a creature and expose it over NFC (phone-to-phone HCE). */
public class EmitActivity extends Activity {
    private AppState state;
    private NfcAdapter nfcAdapter;
    private CreatureAdapter adapter;

    private ListView listView;
    private EditText searchEdit;
    private TextView selectedName;
    private TextView selectedMeta;
    private TextView positionText;
    private TextView nfcStatus;
    private TextView warningText;
    private TextView emptyText;
    private ImageView spriteView;
    private Button prevBtn;
    private Button nextBtn;
    private CheckBox queueCheck;
    private CheckBox localOnlyCheck;
    private CheckBox signedOnlyCheck;

    private boolean updatingUi = false;
    private boolean showLocalOnly = false;
    private boolean showSignedOnly = false;
    private List<CreatureEntry> displayed = new ArrayList<>();

    private final Runnable stateListener = new Runnable() {
        @Override public void run() {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    if (!isFinishing() && !isDestroyed()) refreshUi();
                }
            });
        }
    };

    private final CardEmulator.Listener hceListener = new CardEmulator.Listener() {
        @Override public void onCardDeactivated(int reason, boolean wasRead) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    if (isFinishing() || isDestroyed()) return;
                    if (wasRead && state.queueMode) {
                        boolean moved = advanceDisplayed(1);
                        if (!moved) {
                            state.setQueueMode(false);
                            Toast.makeText(EmitActivity.this,
                                I18n.s("Última criatura de la lista"), Toast.LENGTH_SHORT).show();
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
        UiChrome.addHeader(this, root, I18n.s("Emitir por NFC"),
            I18n.s("Toca una criatura para emitirla; el otro móvil la lee al instante"));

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

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        selectedName = new TextView(this);
        selectedName.setTextSize(18);
        selectedName.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        selectedName.setTextColor(Color.parseColor("#111111"));
        texts.addView(selectedName);

        selectedMeta = new TextView(this);
        selectedMeta.setTextSize(12);
        selectedMeta.setTextColor(Color.parseColor("#444444"));
        selectedMeta.setPadding(0, dp(2), 0, 0);
        texts.addView(selectedMeta);

        positionText = new TextView(this);
        positionText.setTextSize(12);
        positionText.setTextColor(Color.parseColor("#666666"));
        texts.addView(positionText);

        nfcStatus = new TextView(this);
        nfcStatus.setTextSize(12);
        nfcStatus.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        nfcStatus.setPadding(0, dp(4), 0, 0);
        nfcStatus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openNfcSettings(); }
        });
        texts.addView(nfcStatus);

        panel.addView(spriteView);
        panel.addView(texts);
        root.addView(panel);

        warningText = new TextView(this);
        warningText.setTextSize(11);
        warningText.setTextColor(Color.parseColor("#7A4B00"));
        warningText.setBackgroundColor(Color.parseColor("#FFF3CD"));
        warningText.setPadding(dp(8), dp(5), dp(8), dp(5));
        warningText.setText(I18n.s("Sin firma o firma inválida: la app del móvil la marcará como no ")
            + I18n.s("verificada (salvo «Scan unverified cards» o 10 toques). El badge no lee HCE ")
            + I18n.s("Type 4: usa NTAG216 o Chameleon. Las firmas válidas funcionan de móvil a móvil."));
        warningText.setVisibility(View.GONE);
        root.addView(warningText);

        LinearLayout navRow = new LinearLayout(this);
        navRow.setOrientation(LinearLayout.HORIZONTAL);
        navRow.setPadding(0, dp(8), 0, dp(2));
        prevBtn = new Button(this);
        prevBtn.setText(I18n.s("◀ Anterior"));
        prevBtn.setAllCaps(false);
        prevBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { advanceDisplayed(-1); }
        });
        navRow.addView(prevBtn, new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        nextBtn = new Button(this);
        nextBtn.setText(I18n.s("Siguiente ▶"));
        nextBtn.setAllCaps(false);
        nextBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { advanceDisplayed(1); }
        });
        LinearLayout.LayoutParams nextLp = new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nextLp.setMargins(dp(8), 0, 0, 0);
        navRow.addView(nextBtn, nextLp);
        root.addView(navRow);

        queueCheck = new CheckBox(this);
        queueCheck.setText(I18n.s("Modo todas: avanzar automáticamente tras cada lectura"));
        queueCheck.setTextSize(13);
        queueCheck.setTextColor(Color.parseColor("#222222"));
        queueCheck.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                if (!updatingUi) {
                    if (isChecked && state.getSelectedCreature() == null && state.hasCreatures()) {
                        state.selectCreature(state.getSortedCreatures().get(0).id);
                    }
                    state.setQueueMode(isChecked);
                }
            }
        });
        root.addView(queueCheck);

        LinearLayout filters = new LinearLayout(this);
        filters.setOrientation(LinearLayout.HORIZONTAL);
        localOnlyCheck = new CheckBox(this);
        localOnlyCheck.setTextSize(12);
        localOnlyCheck.setTextColor(Color.parseColor("#222222"));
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
                if (o instanceof CreatureEntry) {
                    CreatureEntry c = (CreatureEntry) o;
                    state.selectCreature(c.id);
                    Toast.makeText(EmitActivity.this,
                        I18n.s("Emitiendo por NFC: ") + c.displayName(), Toast.LENGTH_SHORT).show();
                }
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
        boolean nfcEnabled = nfcAdapter != null && nfcAdapter.isEnabled();

        queueCheck.setChecked(state.queueMode);
        localOnlyCheck.setChecked(showLocalOnly);
        localOnlyCheck.setText(I18n.s("Solo almacén (") + state.localCount() + ")");
        signedOnlyCheck.setChecked(showSignedOnly);
        signedOnlyCheck.setText(I18n.s("Solo firmadas (") + state.countSigned() + ")");

        CreatureEntry selected = state.getSelectedCreature();
        List<CreatureEntry> sorted = state.getSortedCreatures();
        int idx = state.getSelectedIndex();
        int total = sorted.size();
        if (selected == null) {
            spriteView.setImageDrawable(null);
            selectedName.setText(I18n.s("Ninguna criatura seleccionada"));
            selectedMeta.setText("");
            positionText.setText("");
            nfcStatus.setText(I18n.s("Carga un backup o escanea una tarjeta."));
            nfcStatus.setTextColor(Color.parseColor("#666666"));
            warningText.setVisibility(View.GONE);
        } else {
            spriteView.setImageBitmap(selected.getSpriteBitmap());
            selectedName.setText(selected.displayName());
            selectedMeta.setText(I18n.s("ID ") + selected.id + " · " + selected.typeName
                + I18n.s(" · Evento ") + selected.eventIdHex + " · " + selected.signatureLabel());
            positionText.setText((idx + 1) + " / " + total
                + (state.queueMode ? I18n.s(" · modo todas") : ""));
            warningText.setVisibility(selected.isSignatureValid() ? View.GONE : View.VISIBLE);
            if (nfcAdapter == null) {
                nfcStatus.setText(I18n.s("Este dispositivo no tiene NFC."));
                nfcStatus.setTextColor(Color.parseColor("#B00020"));
            } else if (!nfcEnabled) {
                nfcStatus.setText(I18n.s("NFC desactivado. Toca aquí para activarlo."));
                nfcStatus.setTextColor(Color.parseColor("#B00020"));
            } else {
                nfcStatus.setText(I18n.s("NFC listo: emitiendo «") + selected.displayName()
                    + I18n.s("». Acerca el otro móvil a la parte trasera."));
                nfcStatus.setTextColor(Color.parseColor("#1B5E20"));
            }
        }
        boolean canOpenNfc = selected != null && nfcAdapter != null && !nfcEnabled;
        nfcStatus.setClickable(canOpenNfc);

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
        displayed = filtered;
        int displayedIndex = -1;
        for (int i = 0; i < displayed.size(); i++) {
            if (displayed.get(i).id.equals(state.currentCreatureId)) {
                displayedIndex = i;
                break;
            }
        }
        prevBtn.setEnabled(displayedIndex > 0);
        nextBtn.setEnabled(displayedIndex >= 0 && displayedIndex < displayed.size() - 1);
        adapter.setItems(filtered, state.currentCreatureId, state.getLocalIds());
        if (!state.hasCreatures()) {
            emptyText.setText(I18n.s("No hay criaturas. Abre un backup o escanea una tarjeta."));
        } else if (showSignedOnly && state.countSigned() == 0) {
            emptyText.setText(I18n.s("No hay criaturas con firma válida. Escanea una tarjeta original."));
        } else {
            emptyText.setText(I18n.s("No hay criaturas que coincidan con la búsqueda."));
        }
    }

    private boolean advanceDisplayed(int delta) {
        if (displayed.isEmpty()) return false;
        int idx = -1;
        for (int i = 0; i < displayed.size(); i++) {
            if (displayed.get(i).id.equals(state.currentCreatureId)) {
                idx = i;
                break;
            }
        }
        int next = idx + delta;
        if (next < 0 || next >= displayed.size()) return false;
        state.selectCreature(displayed.get(next).id);
        return true;
    }

    private void openNfcSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_NFC_SETTINGS));
        } catch (Exception e) {
            Toast.makeText(this, I18n.s("No se pudo abrir los ajustes NFC"), Toast.LENGTH_SHORT).show();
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
        CardEmulator.setEmitting(true);
        CardEmulator.setListener(hceListener);
        refreshUi();
    }

    @Override
    protected void onPause() {
        CardEmulator.setEmitting(false);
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
        super.onDestroy();
    }

    private int dp(int value) {
        return UiChrome.dp(this, value);
    }
}
