package io.github.gohoski.numai.util;

import android.content.Context;
import android.os.Build;
import android.speech.tts.TextToSpeech;

import java.util.Locale;

/**
 * Isolated helper for Text-to-Speech (API 4+).
 * Never instantiate SpeechHelper on Android < 1.6 (API < 4).
 */
public class SpeechHelper {
    private TextToSpeech tts;
    private boolean ready = false;
    private String pendingText;

    public SpeechHelper(Context context) {
        if (Integer.parseInt(Build.VERSION.SDK) < 4) return;
        final Context appCtx = context.getApplicationContext();
        tts = new TextToSpeech(appCtx, new TextToSpeech.OnInitListener() {
            public void onInit(int status) {
                ready = (status == TextToSpeech.SUCCESS);
                if (ready && tts != null) {
                    try {
                        int res = tts.setLanguage(Locale.getDefault());
                        if (res == TextToSpeech.LANG_MISSING_DATA ||
                                res == TextToSpeech.LANG_NOT_SUPPORTED) {
                            tts.setLanguage(Locale.US);
                        }
                    } catch (Exception ignored) {}
                    if (pendingText != null) {
                        String text = pendingText;
                        pendingText = null;
                        speak(text);
                    }
                }
            }
        });
    }

    public boolean speak(String rawMarkdown) {
        if (tts == null) return false;
        String clean = cleanForSpeech(rawMarkdown);
        if (clean.length() == 0) return false;
        if (!ready) {
            pendingText = clean;
            return true;
        }
        if (clean.length() > 3500) {
            clean = clean.substring(0, 3500);
        }
        try {
            tts.speak(clean, TextToSpeech.QUEUE_FLUSH, null);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    public boolean isSpeaking() {
        try {
            return tts != null && tts.isSpeaking();
        } catch (Exception ignored) {
            return false;
        }
    }

    public void stop() {
        pendingText = null;
        try {
            if (tts != null) tts.stop();
        } catch (Exception ignored) {}
    }

    public void shutdown() {
        pendingText = null;
        try {
            if (tts != null) {
                tts.stop();
                tts.shutdown();
            }
        } catch (Exception ignored) {}
        tts = null;
        ready = false;
    }

    public static String cleanForSpeech(String raw) {
        if (raw == null || raw.length() == 0) return "";
        String text = raw;
        int start = text.indexOf("<think>");
        while (start != -1) {
            int end = text.indexOf("</think>", start);
            if (end != -1) {
                text = text.substring(0, start) + text.substring(end + 8);
            } else {
                text = text.substring(0, start);
                break;
            }
            start = text.indexOf("<think>");
        }
        text = text.replaceAll("```[\\s\\S]*?```", " ");
        text = text.replaceAll("\\[([^\\]]+)\\]\\([^)]+\\)", "$1");
        text = text.replace("**", "").replace("__", "").replace("`", "")
                .replace("### ", "").replace("## ", "").replace("# ", "")
                .replace("~~", "");
        return text.trim();
    }
}
