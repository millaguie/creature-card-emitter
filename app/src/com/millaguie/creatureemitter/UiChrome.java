package com.millaguie.creatureemitter;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shared simple screen layout: padded root, back button, title and subtitle. */
final class UiChrome {
    private UiChrome() {}

    static LinearLayout root(Activity activity) {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activity, 16), dp(activity, 8), dp(activity, 16), dp(activity, 4));
        root.setBackgroundColor(Color.parseColor("#FAFAFA"));
        UiInsets.apply(root);
        return root;
    }

    static void addHeader(Activity activity, LinearLayout root, String title, String subtitle) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, 0, 0, dp(activity, 8));

        Button back = new Button(activity);
        back.setText("←");
        back.setAllCaps(false);
        back.setTextSize(20);
        back.setPadding(dp(activity, 4), 0, dp(activity, 8), 0);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { activity.finish(); }
        });
        row.addView(back, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView titleView = new TextView(activity);
        titleView.setText(title);
        titleView.setTextSize(22);
        titleView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        titleView.setTextColor(Color.parseColor("#111111"));
        texts.addView(titleView);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = new TextView(activity);
            sub.setText(subtitle);
            sub.setTextSize(12);
            sub.setTextColor(Color.parseColor("#666666"));
            texts.addView(sub);
        }
        row.addView(texts);
        root.addView(row);
    }

    static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
