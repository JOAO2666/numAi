package io.github.gohoski.numai.data;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

import cc.nnproject.json.JSON;
import cc.nnproject.json.JSONArray;
import cc.nnproject.json.JSONObject;
import io.github.gohoski.numai.BuildConfig;
import io.github.gohoski.numai.model.Chat;
import io.github.gohoski.numai.model.Config;
import io.github.gohoski.numai.model.Message;
import io.github.gohoski.numai.model.Role;

/**
 * Lightweight backup, Markdown export, and Google Drive Storage Access Framework (SAF)
 * integration without external SDK dependencies.
 */
public final class BackupManager {
    public static final String BACKUP_FORMAT = "numai_backup_v1";

    public static final class BackupPayload {
        public String format;
        public String version;
        public long exportedAt;
        public final List<Chat> chats = new ArrayList<Chat>();
        public JSONObject settings;
        public JSONObject stats;
    }

    private BackupManager() {}

    public static String buildBackupJson(List<Chat> chats, JSONObject prefsJson,
            JSONObject statsJson, String appVersion) {
        JSONObject root = new JSONObject();
        root.put("format", BACKUP_FORMAT);
        root.put("version", appVersion == null ? "" : appVersion);
        root.put("exportedAt", System.currentTimeMillis());

        JSONArray chatsArr = new JSONArray();
        if (chats != null) {
            for (int i = 0; i < chats.size(); i++) {
                Chat chat = chats.get(i);
                if (chat != null && chat.getId() != null) {
                    chatsArr.add(chat.toJSONObject());
                }
            }
        }
        root.put("chats", chatsArr);
        if (prefsJson != null) root.put("settings", prefsJson);
        if (statsJson != null) root.put("stats", statsJson);
        return root.build();
    }

    public static BackupPayload parseBackupJson(String rawJson) throws Exception {
        if (rawJson == null || rawJson.trim().length() == 0) {
            throw new IllegalArgumentException("Empty backup file");
        }
        JSONObject root = JSON.getObject(rawJson);
        if (root == null) {
            throw new IllegalArgumentException("Invalid JSON backup");
        }
        String format = root.getNullableString("format");
        JSONArray chatsArr = root.getNullableArray("chats");
        if (chatsArr == null) {
            throw new IllegalArgumentException("Missing chats array");
        }
        BackupPayload payload = new BackupPayload();
        payload.format = format == null ? "" : format;
        payload.version = root.getNullableString("version");
        payload.exportedAt = root.getLong("exportedAt", 0L);
        payload.settings = root.getNullableObject("settings");
        payload.stats = root.getNullableObject("stats");

        for (int i = 0; i < chatsArr.size(); i++) {
            JSONObject chatObj = chatsArr.getObject(i, null);
            if (chatObj != null) {
                Chat chat = Chat.fromJSONObject(chatObj);
                if (chat != null && chat.getId() != null && chat.getId().length() > 0) {
                    payload.chats.add(chat);
                }
            }
        }
        return payload;
    }

    public static String exportChatMarkdown(Chat chat) {
        if (chat == null) return "";
        StringBuilder sb = new StringBuilder();
        String title = chat.getTitle();
        if (title == null || title.trim().length() == 0) title = "numAi Chat";
        sb.append("# ").append(title).append("\n\n");

        List<Message> messages = chat.getMessages();
        if (messages != null) {
            for (int i = 0; i < messages.size(); i++) {
                Message m = messages.get(i);
                if (m == null || m.getRoleEnum() == Role.TOOL) continue;
                if (m.isSent()) {
                    sb.append("## User\n\n");
                    if (m.getInputImages() != null && !m.getInputImages().isEmpty()) {
                        sb.append("_[").append(m.getInputImages().size()).append(" image(s) attached]_\n\n");
                    }
                    if (m.getContent() != null && m.getContent().length() > 0) {
                        sb.append(m.getContent()).append("\n\n");
                    }
                } else {
                    String model = m.getLlm();
                    sb.append("## ").append((model == null || model.length() == 0) ? "Assistant" : model).append("\n\n");
                    String think = m.getThinkingRaw();
                    if (think != null && think.length() > 0) {
                        sb.append("> **Thinking**\n");
                        String[] lines = think.split("\n");
                        for (int l = 0; l < lines.length; l++) {
                            sb.append("> ").append(lines[l]).append("\n");
                        }
                        sb.append("\n");
                    }
                    String display = m.getDisplayRaw();
                    if (display != null && display.length() > 0) {
                        sb.append(display).append("\n\n");
                    }
                }
            }
        }
        return sb.toString();
    }

    public static String buildFullBackupJson(Context context) {
        ChatManager chatManager = ChatManager.getInstance();
        List<Chat> chats = chatManager.getSortedChats();
        for (int i = 0; i < chats.size(); i++) {
            chatManager.ensureMessagesLoaded(context, chats.get(i));
        }

        ConfigManager cm = ConfigManager.getInstance(context);
        Config conf = cm.getConfig();
        JSONObject settings = new JSONObject();
        settings.put("activeProviderId", cm.getActiveProviderId());
        settings.put("baseUrl", conf.getBaseUrl());
        settings.put("chatModel", conf.getChatModel());
        settings.put("thinkingModel", conf.getThinkingModel());
        settings.put("shrinkThink", conf.getShrinkThink());
        settings.put("systemPrompt", conf.getSystemPrompt());
        settings.put("updateDelay", conf.getUpdateDelay());
        settings.put("webSearchEnabled", conf.isWebSearchEnabled());
        settings.put("searchEngine", conf.getSearchEngine());
        settings.put("webFetchEnabled", conf.isWebFetchEnabled());
        settings.put("disableToolsWithImage", conf.isDisableToolsWithImage());
        settings.put("responseStyle", conf.getResponseStyle());
        settings.put("watchMode", conf.getWatchMode());
        settings.put("autoCollapseThinking", conf.isAutoCollapseThinking());
        settings.put("geminiImageModel", cm.getGeminiImageModel());

        JSONObject stats = StatsManager.getInstance(context).toJSONObject();
        return buildBackupJson(chats, settings, stats, BuildConfig.VERSION_NAME);
    }

    public static int restoreFullBackupJson(Context context, String rawJson) throws Exception {
        BackupPayload payload = parseBackupJson(rawJson);
        int imported = ChatManager.getInstance().importChats(context, payload.chats);

        if (payload.settings != null) {
            ConfigManager cm = ConfigManager.getInstance(context);
            Config conf = cm.getConfig();
            JSONObject s = payload.settings;
            if (s.has("systemPrompt")) conf.setSystemPrompt(s.getNullableString("systemPrompt"));
            if (s.has("responseStyle")) conf.setResponseStyle(s.getNullableString("responseStyle"));
            if (s.has("watchMode")) conf.setWatchMode(s.getInt("watchMode", conf.getWatchMode()));
            if (s.has("autoCollapseThinking")) {
                conf.setAutoCollapseThinking(s.getBoolean("autoCollapseThinking", conf.isAutoCollapseThinking()));
            }
            if (s.has("shrinkThink")) conf.setShrinkThink(s.getBoolean("shrinkThink", conf.getShrinkThink()));
            if (s.has("updateDelay")) {
                int delay = s.getInt("updateDelay", conf.getUpdateDelay());
                if (delay >= 10 && delay <= 10000) conf.setUpdateDelay(delay);
            }
            if (s.has("webSearchEnabled")) conf.setWebSearchEnabled(s.getBoolean("webSearchEnabled", conf.isWebSearchEnabled()));
            if (s.has("webFetchEnabled")) conf.setWebFetchEnabled(s.getBoolean("webFetchEnabled", conf.isWebFetchEnabled()));
            if (s.has("disableToolsWithImage")) conf.setDisableToolsWithImage(s.getBoolean("disableToolsWithImage", conf.isDisableToolsWithImage()));
            if (s.has("searchEngine")) {
                String eng = s.getNullableString("searchEngine");
                if (eng != null && eng.length() > 0) conf.setSearchEngine(eng);
            }
            cm.setConfig(conf);
            if (s.has("geminiImageModel")) {
                String imgModel = s.getNullableString("geminiImageModel");
                if (imgModel != null && imgModel.length() > 0) cm.updateGeminiImageModel(imgModel);
            }
        }
        if (payload.stats != null) {
            StatsManager.getInstance(context).mergeFromJSONObject(payload.stats);
        }
        return imported;
    }

    public static boolean launchSaveToDrive(Activity activity, String filename,
            String mimeType, int requestCode) {
        if (activity == null) return false;
        if (Integer.parseInt(Build.VERSION.SDK) >= 19) {
            try {
                Intent intent = new Intent("android.intent.action.CREATE_DOCUMENT");
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType(mimeType == null ? "application/json" : mimeType);
                intent.putExtra("android.intent.extra.TITLE", filename);
                if (activity.getPackageManager().resolveActivity(intent, 0) != null) {
                    activity.startActivityForResult(intent, requestCode);
                    return true;
                }
            } catch (Exception ignored) {}
        }
        return false;
    }

    public static void launchRestoreFromDrive(Activity activity, int requestCode) {
        if (activity == null) return;
        if (Integer.parseInt(Build.VERSION.SDK) >= 19) {
            try {
                Intent intent = new Intent("android.intent.action.OPEN_DOCUMENT");
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                if (activity.getPackageManager().resolveActivity(intent, 0) != null) {
                    activity.startActivityForResult(intent, requestCode);
                    return;
                }
            } catch (Exception ignored) {}
        }
        Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
        fallback.setType("*/*");
        activity.startActivityForResult(Intent.createChooser(fallback, filenameHint()), requestCode);
    }

    private static String filenameHint() {
        return "numAi backup";
    }

    public static void shareTextToDrive(Context context, String subject, String content) {
        if (context == null || content == null) return;
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_SUBJECT, subject == null ? "numAi" : subject);
        intent.putExtra(Intent.EXTRA_TEXT, content);
        context.startActivity(Intent.createChooser(intent, subject == null ? "numAi" : subject));
    }

    public static void writeTextToUri(Context context, Uri uri, String content) throws IOException {
        OutputStream os = null;
        try {
            os = context.getContentResolver().openOutputStream(uri);
            if (os == null) throw new IOException("Cannot open output stream");
            byte[] data = (content == null ? "" : content).getBytes("UTF-8");
            os.write(data);
            os.flush();
        } finally {
            if (os != null) {
                try { os.close(); } catch (IOException ignored) {}
            }
        }
    }

    public static String readTextFromUri(Context context, Uri uri) throws IOException {
        InputStream is = null;
        try {
            is = context.getContentResolver().openInputStream(uri);
            if (is == null) throw new IOException("Cannot open input stream");
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int len;
            while ((len = is.read(buffer)) != -1) {
                baos.write(buffer, 0, len);
            }
            return baos.toString("UTF-8");
        } finally {
            if (is != null) {
                try { is.close(); } catch (IOException ignored) {}
            }
        }
    }
}
