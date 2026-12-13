package io.github.gohoski.numai.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

import io.github.gohoski.numai.R;
import io.github.gohoski.numai.data.ChatManager;
import io.github.gohoski.numai.data.ConfigManager;
import io.github.gohoski.numai.data.StatsManager;
import io.github.gohoski.numai.util.WatchUiHelper;

/** Compact scrollable dialog displaying smartwatch diagnostics, usage stats, and active possibilities. */
public final class StatsDialog {
    private StatsDialog() {}

    public static void show(final Context context) {
        if (context == null) return;
        boolean portuguese = "pt".equalsIgnoreCase(Locale.getDefault().getLanguage());
        boolean watchMode = WatchUiHelper.isWatchMode(context,
                ConfigManager.getInstance(context).getWatchMode());

        String report = StatsManager.getInstance(context)
                .buildDiagnosticReport(context, portuguese);

        ScrollView scroll = new ScrollView(context);
        TextView text = new TextView(context);
        int pad = WatchUiHelper.dp(context, watchMode ? 8 : 14);
        text.setPadding(pad, pad, pad, pad);
        text.setTextSize(watchMode ? 11f : 12.5f);
        text.setTypeface(Typeface.MONOSPACE);
        text.setText(report);
        scroll.addView(text);

        new AlertDialog.Builder(context)
                .setTitle(R.string.stats_title)
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, null)
                .setNeutralButton(R.string.stats_clear_orphans, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        ChatManager.getInstance().cleanupOrphanedImages(context);
                        Toast.makeText(context, R.string.stats_orphans_cleaned,
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(R.string.stats_reset, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        new AlertDialog.Builder(context)
                                .setTitle(R.string.stats_reset)
                                .setMessage(R.string.stats_reset_confirm)
                                .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                                    public void onClick(DialogInterface d, int w) {
                                        StatsManager.getInstance(context).reset();
                                        Toast.makeText(context, R.string.stats_reset_done,
                                                Toast.LENGTH_SHORT).show();
                                    }
                                })
                                .setNegativeButton(android.R.string.cancel, null)
                                .show();
                    }
                })
                .show();
    }
}
