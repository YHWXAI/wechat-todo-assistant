package com.wechattodo.assistant;

import android.app.AlertDialog;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;

import static android.view.View.MeasureSpec;

/** Keep editor actions above a docked keyboard without hiding navigation during search. */
final class EditorLayout {
    private final View navigation;
    private boolean editing, docked;

    EditorLayout(View root, View navigation) {
        this.navigation = navigation;
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            var safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            var ime = insets.getInsets(WindowInsets.Type.ime());
            docked = insets.isVisible(WindowInsets.Type.ime()) && ime.bottom > safe.bottom;
            view.setPadding(safe.left, safe.top, safe.right, Math.max(safe.bottom, ime.bottom));
            updateNavigation();
            return insets;
        });
    }

    static AlertDialog confirmDiscard(Context context, Runnable leave) {
        return new ThemeUi.Builder(context).setTitle("放弃未保存的修改？")
                .setNegativeButton("继续编辑", null)
                .setPositiveButton("放弃", (dialog, which) -> leave.run()).show();
    }

    void editing(boolean value) {
        editing = value;
        updateNavigation();
    }

    boolean typing() {
        return editing && docked;
    }

    private void updateNavigation() {
        navigation.setVisibility(typing() ? View.GONE : View.VISIBLE);
    }

    // Measure even a folded row, so the next decision never depends on its prior visibility.
    static int rowHeight(View child, int innerWidth) {
        var lp = (ViewGroup.MarginLayoutParams) child.getLayoutParams();
        int height = lp.height;
        if (height < 0) {
            int width = Math.max(0, innerWidth - lp.leftMargin - lp.rightMargin);
            child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            height = child.getMeasuredHeight();
        }
        return height + lp.topMargin + lp.bottomMargin;
    }

    static void showPhotos(View strip, View shortcut, boolean full) {
        strip.setVisibility(full ? View.VISIBLE : View.GONE);
        // Reserve the header slot even while the full strip is visible.
        shortcut.setVisibility(full ? View.INVISIBLE : View.VISIBLE);
    }
}
