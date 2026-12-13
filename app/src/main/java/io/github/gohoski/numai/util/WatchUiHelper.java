package io.github.gohoski.numai.util;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.util.DisplayMetrics;

import java.util.List;

/**
 * Detects compact smartwatch screens, calculates dp pixel sizes,
 * and checks voice input availability safely down to Android API 1.
 */
public final class WatchUiHelper {
    public static final int MODE_AUTO = 0;
    public static final int MODE_ON = 1;
    public static final int MODE_OFF = 2;

    private WatchUiHelper() {}

    public static boolean isCompactScreen(int widthDp, int heightDp) {
        if (widthDp <= 0 || heightDp <= 0) return false;
        int minDim = Math.min(widthDp, heightDp);
        int maxDim = Math.max(widthDp, heightDp);
        return minDim <= 340 || maxDim <= 440;
    }

    public static boolean isWatchMode(Context context, int modePref) {
        if (modePref == MODE_ON) return true;
        if (modePref == MODE_OFF || context == null) return false;
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        if (dm == null || dm.density <= 0f) return false;
        int widthDp = Math.round(dm.widthPixels / dm.density);
        int heightDp = Math.round(dm.heightPixels / dm.density);
        return isCompactScreen(widthDp, heightDp);
    }

    public static int dp(Context context, int value) {
        if (context == null) return value;
        float density = context.getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }

    public static boolean isVoiceInputAvailable(Context context) {
        if (context == null || Integer.parseInt(Build.VERSION.SDK) < 3) return false;
        try {
            Intent intent = new Intent("android.speech.action.RECOGNIZE_SPEECH");
            PackageManager pm = context.getPackageManager();
            List<ResolveInfo> list = pm.queryIntentActivities(intent, 0);
            return list != null && !list.isEmpty();
        } catch (Exception ignored) {
            return false;
        }
    }

    public static Intent createVoiceInputIntent(String prompt) {
        Intent intent = new Intent("android.speech.action.RECOGNIZE_SPEECH");
        intent.putExtra("android.speech.extra.LANGUAGE_MODEL", "free_form");
        if (prompt != null && prompt.length() > 0) {
            intent.putExtra("android.speech.extra.PROMPT", prompt);
        }
        return intent;
    }
}
