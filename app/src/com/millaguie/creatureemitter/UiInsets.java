package com.millaguie.creatureemitter;

import android.view.View;
import android.view.WindowInsets;

/** Applies system-bar insets as padding (needed for edge-to-edge on targetSdk 35+). */
final class UiInsets {
    private UiInsets() {}

    static void apply(final View view) {
        final int baseLeft = view.getPaddingLeft();
        final int baseTop = view.getPaddingTop();
        final int baseRight = view.getPaddingRight();
        final int baseBottom = view.getPaddingBottom();
        view.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                int left = insets.getSystemWindowInsetLeft();
                int top = insets.getSystemWindowInsetTop();
                int right = insets.getSystemWindowInsetRight();
                int bottom = insets.getSystemWindowInsetBottom();
                v.setPadding(baseLeft + left, baseTop + top,
                    baseRight + right, baseBottom + bottom);
                return insets;
            }
        });
        view.requestApplyInsets();
    }
}
