package com.wechattodo.assistant;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.ScaleDrawable;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

final class UpdateDownloadView extends LinearLayout {
    private static final double BYTES_PER_MIB = 1024d * 1024d;

    private final TextView status;
    private final TextView percent;
    private final ProgressBar meter;
    private final TextView size;

    UpdateDownloadView(Context context) {
        super(context);
        setOrientation(VERTICAL);

        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        status = new TextView(context);
        status.setTextSize(14);
        status.setTextColor(ThemeUi.MUTED_TEXT);
        row.addView(status, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        percent = new TextView(context);
        percent.setTextSize(16);
        percent.setTextColor(ThemeUi.GREEN);
        percent.setTypeface(Typeface.create(Typeface.DEFAULT, 600, false));
        percent.setPaddingRelative(dp(8), 0, 0, 0);
        row.addView(percent, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        meter = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        meter.setIndeterminate(false);
        meter.setMax(100);
        GradientDrawable track = rounded(0xffdce2dc);
        ScaleDrawable fill = new ScaleDrawable(rounded(ThemeUi.OLIVE), Gravity.START, 1f, 0f);
        LayerDrawable layers = new LayerDrawable(new android.graphics.drawable.Drawable[]{track, fill});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        meter.setProgressDrawable(layers);
        meter.setContentDescription(context.getString(R.string.update_download_progress));
        LayoutParams meterLayout = new LayoutParams(LayoutParams.MATCH_PARENT, dp(7));
        meterLayout.topMargin = dp(8);
        addView(meter, meterLayout);

        size = new TextView(context);
        size.setTextSize(12);
        size.setTextColor(ThemeUi.MUTED_TEXT);
        LayoutParams sizeLayout = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        sizeLayout.topMargin = dp(6);
        addView(size, sizeLayout);
        showMessage(context.getString(R.string.checking_update));
    }

    void showMessage(String message) {
        status.setText(message);
        percent.setVisibility(GONE);
        meter.setVisibility(GONE);
        size.setVisibility(GONE);
    }

    void showDownloaded(String version, boolean delta, long downloaded, long total) {
        int label = delta ? R.string.downloading_delta : R.string.downloading_update;
        status.setText(getContext().getString(label, version));
        percent.setVisibility(VISIBLE);
        meter.setVisibility(VISIBLE);
        size.setVisibility(VISIBLE);
        int value = (int) (downloaded * 100 / total);
        meter.setProgress(value);
        percent.setText(getContext().getString(R.string.update_download_percent, value));
        size.setText(getContext().getString(R.string.update_download_size,
                downloaded / BYTES_PER_MIB, total / BYTES_PER_MIB));
        if (downloaded == total) {
            status.setText(R.string.verifying_update);
        }
    }

    private GradientDrawable rounded(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(4));
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
