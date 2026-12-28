package com.millaguie.creatureemitter;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** List adapter showing sprite, name, ID, type and event. */
public final class CreatureAdapter extends BaseAdapter {
    private final Context context;
    private List<CreatureEntry> items = new ArrayList<>();
    private String selectedId;
    private Set<String> localIds = new HashSet<>();

    public CreatureAdapter(Context context) {
        this.context = context;
    }

    public void setItems(List<CreatureEntry> newItems, String selectedId, Set<String> localIds) {
        this.items = newItems != null ? newItems : new ArrayList<CreatureEntry>();
        this.selectedId = selectedId;
        this.localIds = localIds != null ? localIds : new HashSet<String>();
        notifyDataSetChanged();
    }

    @Override public int getCount() { return items.size(); }
    @Override public Object getItem(int pos) { return items.get(pos); }
    @Override public long getItemId(int pos) { return items.get(pos).id.hashCode(); }

    private static final class Holder {
        final LinearLayout row;
        final ImageView sprite;
        final TextView title;
        final TextView subtitle;
        Holder(LinearLayout row, ImageView sprite, TextView title, TextView subtitle) {
            this.row = row; this.sprite = sprite; this.title = title; this.subtitle = subtitle;
        }
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        Holder h;
        if (convertView == null) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            int p = dp(10);
            row.setPadding(p, dp(7), p, dp(7));
            row.setLayoutParams(new AbsListView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            ImageView img = new ImageView(context);
            int size = dp(52);
            LinearLayout.LayoutParams imgLp = new LinearLayout.LayoutParams(size, size);
            imgLp.setMargins(0, 0, dp(12), 0);
            img.setLayoutParams(imgLp);
            img.setScaleType(ImageView.ScaleType.FIT_CENTER);
            img.setBackgroundColor(Color.WHITE);
            img.setPadding(dp(2), dp(2), dp(2), dp(2));

            LinearLayout texts = new LinearLayout(context);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView title = new TextView(context);
            title.setTextSize(16);
            title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            title.setTextColor(Color.parseColor("#1A1A1A"));

            TextView sub = new TextView(context);
            sub.setTextSize(12);
            sub.setTextColor(Color.parseColor("#555555"));
            sub.setPadding(0, dp(2), 0, 0);

            texts.addView(title);
            texts.addView(sub);
            row.addView(img);
            row.addView(texts);
            h = new Holder(row, img, title, sub);
            row.setTag(h);
            convertView = row;
        } else {
            h = (Holder) convertView.getTag();
        }

        CreatureEntry c = items.get(position);
        h.title.setText(c.displayName());
        h.subtitle.setText("ID " + c.id + " · " + c.typeName + " · Evento " + c.eventIdHex
            + (c.hasEmptySignature() ? " · SIN FIRMA" : " · FIRMA ✓")
            + (c.verified ? "" : " · no verificada")
            + (c.getSecret().isEmpty() ? "" : " · secret ✓")
            + (localIds.contains(c.id) ? " · LOCAL" : ""));
        h.sprite.setImageBitmap(c.getSpriteBitmap());
        h.row.setBackgroundColor(c.id.equals(selectedId)
            ? Color.parseColor("#DCEBFF") : Color.TRANSPARENT);
        return convertView;
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
