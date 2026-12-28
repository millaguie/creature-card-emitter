package com.millaguie.creatureemitter;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;

/** Lets the user edit name/traits/type/IDs/secret and save the result as a new local card. */
public class EditCreatureActivity extends Activity {
    private AppState state;
    private CreatureEntry original;

    private EditText nameEdit;
    private EditText trait1Edit;
    private EditText trait2Edit;
    private EditText trait3Edit;
    private Spinner typeSpinner;
    private EditText eventEdit;
    private EditText idEdit;
    private EditText secretEdit;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        state = AppState.get();
        state.ensureLoadedAsync(getApplicationContext(), new Runnable() {
            @Override public void run() {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        original = state.getSelectedCreature();
                        if (original == null) {
                            Toast.makeText(EditCreatureActivity.this,
                                I18n.s("Selecciona una criatura primero"),
                                Toast.LENGTH_SHORT).show();
                            finish();
                            return;
                        }
                        setContentView(buildUi());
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

        UiChrome.addHeader(this, root, I18n.s("Editar criatura"),
            I18n.s("Guarda una copia nueva sin modificar la original"));

        TextView intro = new TextView(this);
        intro.setText(I18n.s("Original: ") + original.displayName() + " (" + original.id + "). "
            + I18n.s("El sprite se conserva; la nueva tarjeta se guarda sin firma en el almacén local ")
            + I18n.s("y se selecciona para emitir por NFC."));
        intro.setTextSize(12);
        intro.setTextColor(Color.parseColor("#555555"));
        intro.setPadding(0, dp(4), 0, dp(10));
        root.addView(intro);

        nameEdit = addField(root, I18n.s("Nombre (máx. 24; A-Z a-z 0-9 espacio guion)"), original.name);
        trait1Edit = addField(root, I18n.s("Trait 1 (máx. 16)"), original.trait1);
        trait2Edit = addField(root, I18n.s("Trait 2 (máx. 16)"), original.trait2);
        trait3Edit = addField(root, I18n.s("Trait 3 (máx. 16)"), original.trait3);

        addLabel(root, I18n.s("Tipo"));
        typeSpinner = new Spinner(this);
        String[] typeNames = new String[8];
        for (int i = 1; i <= 8; i++) typeNames[i - 1] = i + " · " + Palettes.typeName(i);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
            android.R.layout.simple_spinner_dropdown_item, typeNames);
        typeSpinner.setAdapter(adapter);
        typeSpinner.setSelection(Math.max(0, Math.min(7, original.typeId - 1)));
        root.addView(typeSpinner, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        eventEdit = addField(root, I18n.s("Event ID (4 hex)"), original.eventIdHex);
        eventEdit.setSingleLine(true);
        idEdit = addField(root, I18n.s("Nuevo Creature ID (4 hex, debe ser nuevo)"), generateNewId());
        idEdit.setSingleLine(true);
        secretEdit = addField(root, I18n.s("Secret (texto, máx. 24 bytes UTF-8)"), original.getSecret());
        secretEdit.setSingleLine(true);

        Button save = new Button(this);
        save.setText(I18n.s("Guardar como nueva criatura"));
        save.setAllCaps(false);
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { saveAsNew(); }
        });
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        saveLp.setMargins(0, dp(14), 0, 0);
        root.addView(save, saveLp);

        Button cancel = new Button(this);
        cancel.setText(I18n.s("Cancelar"));
        cancel.setAllCaps(false);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        root.addView(cancel, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        UiInsets.apply(scroll);
        return scroll;
    }

    private TextView addLabel(LinearLayout root, String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(12);
        label.setTextColor(Color.parseColor("#444444"));
        label.setPadding(0, dp(8), 0, dp(2));
        root.addView(label);
        return label;
    }

    private EditText addField(LinearLayout root, String label, String value) {
        addLabel(root, label);
        EditText edit = new EditText(this);
        edit.setText(value != null ? value : "");
        edit.setTextSize(15);
        edit.setSingleLine(true);
        root.addView(edit, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return edit;
    }

    private String generateNewId() {
        Random random = new Random();
        for (int i = 0; i < 5000; i++) {
            String id = String.format(Locale.ROOT, "%04X", random.nextInt(0x10000));
            if (!state.hasCreature(id)) return id;
        }
        return "0001";
    }

    private static boolean validAlphabet(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (CreatureEntry.ALPHABET.indexOf(text.charAt(i)) < 0) return false;
        }
        return true;
    }

    private static byte[] encode6Bit(String text, int charCount, int byteCount) {
        byte[] out = new byte[byteCount];
        int bitBuffer = 0;
        int bitsInBuffer = 0;
        int pos = 0;
        for (int i = 0; i < charCount; i++) {
            char ch = i < text.length() ? text.charAt(i) : ' ';
            int idx = CreatureEntry.ALPHABET.indexOf(ch);
            if (idx < 0) idx = 0;
            bitBuffer |= (idx & 0x3F) << bitsInBuffer;
            bitsInBuffer += 6;
            while (bitsInBuffer >= 8 && pos < byteCount) {
                out[pos++] = (byte) (bitBuffer & 0xFF);
                bitBuffer >>>= 8;
                bitsInBuffer -= 8;
            }
        }
        if (pos < byteCount) out[pos] = (byte) (bitBuffer & 0xFF);
        return out;
    }

    private void saveAsNew() {
        String name = nameEdit.getText().toString().trim();
        String t1 = trait1Edit.getText().toString().trim();
        String t2 = trait2Edit.getText().toString().trim();
        String t3 = trait3Edit.getText().toString().trim();
        if (name.isEmpty()) { error(I18n.s("El nombre no puede estar vacío")); return; }
        if (!validAlphabet(name) || !validAlphabet(t1) || !validAlphabet(t2) || !validAlphabet(t3)) {
            error(I18n.s("Solo se permiten letras A-Z/a-z, números 0-9, espacio y guion"));
            return;
        }
        if (name.length() > 24 || t1.length() > 16 || t2.length() > 16 || t3.length() > 16) {
            error(I18n.s("Nombre máx. 24 caracteres; traits máx. 16"));
            return;
        }
        String eventStr = eventEdit.getText().toString().trim();
        String idStr = idEdit.getText().toString().trim().toUpperCase(Locale.ROOT);
        if (!eventStr.matches("[0-9A-Fa-f]{4}")) { error(I18n.s("Event ID debe ser 4 hex")); return; }
        if (!idStr.matches("[0-9A-F]{4}")) { error(I18n.s("Creature ID debe ser 4 hex")); return; }
        if (state.hasCreature(idStr)) {
            error(I18n.s("El ID ") + idStr + I18n.s(" ya existe. Elige un ID nuevo."));
            return;
        }
        String secret = secretEdit.getText().toString();
        byte[] secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length > 24) { error(I18n.s("El secret ocupa más de 24 bytes UTF-8")); return; }

        int eventId = Integer.parseInt(eventStr, 16);
        int creatureId = Integer.parseInt(idStr, 16);
        int typeId = typeSpinner.getSelectedItemPosition() + 1;

        byte[] card = Arrays.copyOf(original.card, 858);
        card[0] = (byte) ((eventId >> 8) & 0xFF);
        card[1] = (byte) (eventId & 0xFF);
        card[2] = (byte) typeId;
        card[3] = (byte) ((creatureId >> 8) & 0xFF);
        card[4] = (byte) (creatureId & 0xFF);
        card[5] = 0; // customFlags
        card[6] = 0; // playerId
        card[7] = 0;
        card[8] = 0;
        // Sprite 9..730 remains from original.
        System.arraycopy(encode6Bit(name, 24, 18), 0, card, 731, 18);
        System.arraycopy(encode6Bit(t1, 16, 12), 0, card, 749, 12);
        System.arraycopy(encode6Bit(t2, 16, 12), 0, card, 761, 12);
        System.arraycopy(encode6Bit(t3, 16, 12), 0, card, 773, 12);
        Arrays.fill(card, 785, 809, (byte) 0);
        System.arraycopy(secretBytes, 0, card, 785, secretBytes.length);
        Arrays.fill(card, 809, 857, (byte) 0); // new card is unsigned
        card[857] = 0;

        CreatureEntry edited = CreatureEntry.fromRawCard(card, false, I18n.s("Editada"));
        if (edited == null) { error(I18n.s("No se pudo construir la criatura")); return; }
        if (!state.addScannedCard(getApplicationContext(), edited)) {
            error(I18n.s("No se pudo guardar en el almacén local."));
            return;
        }
        Toast.makeText(this, I18n.s("Guardada como nueva: ") + edited.displayName()
            + " (" + edited.id + ")", Toast.LENGTH_LONG).show();
        finish();
    }

    private void error(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
