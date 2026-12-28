package com.millaguie.creatureemitter;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** Home dashboard: clear entry points to each section of the app. */
public class MainActivity extends Activity {
    private AppState state;
    private TextView summaryText;
    private LinearLayout quickContainer;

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
        state.addListener(stateListener);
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
        UiChrome.addHeader(this, root, "Creature Emitter",
            I18n.s("Elige una sección; dentro de cada pantalla puedes volver con ←"));

        LinearLayout summary = new LinearLayout(this);
        summary.setOrientation(LinearLayout.VERTICAL);
        summary.setPadding(dp(14), dp(12), dp(14), dp(12));
        summary.setBackgroundColor(Color.parseColor("#EEF2F7"));
        summaryText = new TextView(this);
        summaryText.setTextSize(13);
        summaryText.setTextColor(Color.parseColor("#333333"));
        summaryText.setLineSpacing(dp(2), 1f);
        summary.addView(summaryText);
        LinearLayout.LayoutParams sumLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sumLp.setMargins(0, 0, 0, dp(12));
        root.addView(summary, sumLp);

        LinearLayout quickHeader = new LinearLayout(this);
        quickHeader.setOrientation(LinearLayout.HORIZONTAL);
        quickHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView quickTitle = new TextView(this);
        quickTitle.setText(I18n.s("Accesos rápidos"));
        quickTitle.setTextSize(16);
        quickTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        quickTitle.setTextColor(Color.parseColor("#111111"));
        quickTitle.setLayoutParams(new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        quickHeader.addView(quickTitle);
        Button configQuick = new Button(this);
        configQuick.setText(I18n.s("Configurar"));
        configQuick.setAllCaps(false);
        configQuick.setTextSize(12);
        configQuick.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, QuickActionsActivity.class));
            }
        });
        quickHeader.addView(configQuick, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(quickHeader);

        quickContainer = new LinearLayout(this);
        quickContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams quickLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        quickLp.setMargins(0, dp(2), 0, dp(8));
        root.addView(quickContainer, quickLp);

        addAction(root, I18n.s("Emitir por NFC"),
            I18n.s("Elige una criatura y emítela al instante; o todas una a una."),
            EmitActivity.class);
        addAction(root, I18n.s("Almacén local"),
            I18n.s("Consulta tus criaturas guardadas, importa desde backups y edita creando nuevas."),
            VaultActivity.class);
        addAction(root, I18n.s("Tarjetas físicas"),
            I18n.s("Escanea una tarjeta real con su firma o escribe un duplicado en una NTAG216."),
            CardsActivity.class);
        addAction(root, I18n.s("Backups y transferencia"),
            I18n.s("Abre archivos .journal, crea un remix y envía o recibe backups por NFC."),
            BackupActivity.class);

        TextView footer = new TextView(this);
        footer.setTextSize(11);
        footer.setTextColor(Color.parseColor("#777777"));
        footer.setPadding(0, dp(6), 0, 0);
        footer.setText(I18n.s("La app no tiene permiso de Internet. Los backups contienen secrets y ")
            + I18n.s("claves de jugador: trátalos como archivos sensibles."));
        root.addView(footer);
        return root;
    }

    private void addAction(LinearLayout root, String title, String description,
                           final Class<?> target) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(16), dp(14), dp(14), dp(14));
        card.setBackgroundColor(Color.WHITE);
        card.setElevation(dp(2));
        card.setClickable(true);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, target));
            }
        });

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextSize(18);
        titleView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        titleView.setTextColor(Color.parseColor("#111111"));
        TextView descView = new TextView(this);
        descView.setText(description);
        descView.setTextSize(13);
        descView.setTextColor(Color.parseColor("#555555"));
        descView.setPadding(0, dp(2), 0, 0);
        texts.addView(titleView);
        texts.addView(descView);

        TextView arrow = new TextView(this);
        arrow.setText("›");
        arrow.setTextSize(30);
        arrow.setTextColor(Color.parseColor("#888888"));
        arrow.setPadding(dp(10), 0, 0, 0);

        card.addView(texts);
        card.addView(arrow);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(10));
        root.addView(card, lp);
    }

    private void refreshUi() {
        CreatureEntry selected = state.getSelectedCreature();
        String selectedLine = selected == null
            ? I18n.s("Ninguna criatura seleccionada")
            : I18n.s("Seleccionada: ") + selected.displayName() + " (" + selected.id + ")"
                + " · " + selected.signatureLabel();
        String summary = I18n.s("Backups: ") + state.backupCount()
            + I18n.s(" · Criaturas: ") + state.creatureCount()
            + I18n.s("\nAlmacén local: ") + state.localCount()
            + I18n.s(" · Firmadas: ") + state.countSigned()
            + "\n" + selectedLine;
        List<String> errors = state.getLoadErrorsSnapshot();
        if (!errors.isEmpty()) summary += I18n.s("\nError: ") + errors.get(0);
        summaryText.setText(summary);
        refreshQuickActions();
    }

    private void refreshQuickActions() {
        quickContainer.removeAllViews();
        List<String> keys = QuickActions.load(this);
        if (keys.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(I18n.s("Sin accesos rápidos. Pulsa Configurar para añadir acciones."));
            empty.setTextSize(12);
            empty.setTextColor(Color.parseColor("#666666"));
            empty.setPadding(0, dp(4), 0, dp(4));
            quickContainer.addView(empty);
            return;
        }
        for (final String key : keys) {
            Button button = new Button(this);
            button.setText(QuickActions.label(this, key));
            button.setAllCaps(false);
            button.setTextSize(14);
            button.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    startActivity(QuickActions.intentFor(MainActivity.this, key));
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, 0, dp(4));
            quickContainer.addView(button, lp);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshUi();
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
