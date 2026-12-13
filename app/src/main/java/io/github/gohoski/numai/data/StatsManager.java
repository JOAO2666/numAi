package io.github.gohoski.numai.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.DisplayMetrics;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import cc.nnproject.json.JSON;
import cc.nnproject.json.JSONArray;
import cc.nnproject.json.JSONObject;
import io.github.gohoski.numai.api.ApiManager;
import io.github.gohoski.numai.mcp.McpConfigManager;
import io.github.gohoski.numai.model.Chat;
import io.github.gohoski.numai.model.Config;
import io.github.gohoski.numai.model.Message;
import io.github.gohoski.numai.util.WatchUiHelper;

/**
 * Lightweight, dependency-free telemetry and diagnostics collector backed by SharedPreferences.
 */
public class StatsManager {
    private static final String PREFS_NAME = "numAi_stats";
    private static final String KEY_TOTAL_REQUESTS = "totalRequests";
    private static final String KEY_SUCCESSFUL_REQUESTS = "successfulRequests";
    private static final String KEY_FAILED_REQUESTS = "failedRequests";
    private static final String KEY_PROMPT_TOKENS = "promptTokens";
    private static final String KEY_COMPLETION_TOKENS = "completionTokens";
    private static final String KEY_THOUGHT_TOKENS = "thoughtTokens";
    private static final String KEY_IMAGES_SENT = "imagesSent";
    private static final String KEY_IMAGES_GENERATED = "imagesGenerated";
    private static final String KEY_TOOL_CALLS = "toolCalls";
    private static final String KEY_TOTAL_LATENCY_MS = "totalLatencyMs";
    private static final String KEY_LATENCY_COUNT = "latencyCount";
    private static final String KEY_LAST_LATENCY_MS = "lastLatencyMs";
    private static final String KEY_LAST_TTFT_MS = "lastTtftMs";
    private static final String KEY_EXACT_USAGE_COUNT = "exactUsageCount";
    private static final String KEY_MODEL_USAGE = "modelUsageJson";

    public static final class ModelUsage {
        public final String modelId;
        public long requests;
        public long errors;
        public long promptTokens;
        public long completionTokens;
        public long thoughtTokens;
        public long totalLatencyMs;

        public ModelUsage(String modelId) {
            this.modelId = modelId == null ? "unknown" : modelId;
        }
    }

    public static final class StorageSnapshot {
        public int chatCount;
        public int messageCount;
        public long chatBytes;
        public long imageBytes;
        public int imageFiles;
        public long otherBytes;
    }

    private static StatsManager instance;
    private final SharedPreferences prefs;

    private StatsManager(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static synchronized StatsManager getInstance(Context context) {
        if (instance == null) {
            instance = new StatsManager(context);
        }
        return instance;
    }

    public static int estimateTokens(String text) {
        if (text == null || text.length() == 0) return 0;
        return Math.max(1, (text.length() + 3) / 4);
    }

    public static String formatBytes(long bytes) {
        if (bytes < 1024L) return bytes + " B";
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    public static String formatDuration(long ms) {
        if (ms <= 0L) return "0 ms";
        if (ms < 1000L) return ms + " ms";
        return String.format(Locale.US, "%.1fs", ms / 1000.0);
    }

    public synchronized void recordRequest(
            String providerId,
            String model,
            long latencyMs,
            long ttftMs,
            int promptTokens,
            int completionTokens,
            int thoughtTokens,
            boolean exactUsage,
            int imagesSent,
            int toolCalls,
            boolean success) {
        SharedPreferences.Editor editor = prefs.edit();
        editor.putLong(KEY_TOTAL_REQUESTS, prefs.getLong(KEY_TOTAL_REQUESTS, 0L) + 1L);
        if (success) {
            editor.putLong(KEY_SUCCESSFUL_REQUESTS, prefs.getLong(KEY_SUCCESSFUL_REQUESTS, 0L) + 1L);
        } else {
            editor.putLong(KEY_FAILED_REQUESTS, prefs.getLong(KEY_FAILED_REQUESTS, 0L) + 1L);
        }
        if (promptTokens > 0) {
            editor.putLong(KEY_PROMPT_TOKENS, prefs.getLong(KEY_PROMPT_TOKENS, 0L) + promptTokens);
        }
        if (completionTokens > 0) {
            editor.putLong(KEY_COMPLETION_TOKENS, prefs.getLong(KEY_COMPLETION_TOKENS, 0L) + completionTokens);
        }
        if (thoughtTokens > 0) {
            editor.putLong(KEY_THOUGHT_TOKENS, prefs.getLong(KEY_THOUGHT_TOKENS, 0L) + thoughtTokens);
        }
        if (exactUsage) {
            editor.putLong(KEY_EXACT_USAGE_COUNT, prefs.getLong(KEY_EXACT_USAGE_COUNT, 0L) + 1L);
        }
        if (imagesSent > 0) {
            editor.putLong(KEY_IMAGES_SENT, prefs.getLong(KEY_IMAGES_SENT, 0L) + imagesSent);
        }
        if (toolCalls > 0) {
            editor.putLong(KEY_TOOL_CALLS, prefs.getLong(KEY_TOOL_CALLS, 0L) + toolCalls);
        }
        if (latencyMs > 0L) {
            editor.putLong(KEY_TOTAL_LATENCY_MS, prefs.getLong(KEY_TOTAL_LATENCY_MS, 0L) + latencyMs);
            editor.putLong(KEY_LATENCY_COUNT, prefs.getLong(KEY_LATENCY_COUNT, 0L) + 1L);
            editor.putLong(KEY_LAST_LATENCY_MS, latencyMs);
        }
        if (ttftMs > 0L) {
            editor.putLong(KEY_LAST_TTFT_MS, ttftMs);
        }

        String key = formatModelKey(providerId, model);
        Map<String, ModelUsage> map = loadModelUsageMap();
        ModelUsage entry = map.get(key);
        if (entry == null) {
            entry = new ModelUsage(key);
            map.put(key, entry);
        }
        entry.requests++;
        if (!success) entry.errors++;
        entry.promptTokens += Math.max(0, promptTokens);
        entry.completionTokens += Math.max(0, completionTokens);
        entry.thoughtTokens += Math.max(0, thoughtTokens);
        entry.totalLatencyMs += Math.max(0L, latencyMs);
        editor.putString(KEY_MODEL_USAGE, encodeModelUsageMap(map));
        editor.commit();
    }

    public synchronized void recordImageGenerated(String model, long latencyMs, boolean success) {
        SharedPreferences.Editor editor = prefs.edit();
        editor.putLong(KEY_TOTAL_REQUESTS, prefs.getLong(KEY_TOTAL_REQUESTS, 0L) + 1L);
        if (success) {
            editor.putLong(KEY_SUCCESSFUL_REQUESTS, prefs.getLong(KEY_SUCCESSFUL_REQUESTS, 0L) + 1L);
            editor.putLong(KEY_IMAGES_GENERATED, prefs.getLong(KEY_IMAGES_GENERATED, 0L) + 1L);
        } else {
            editor.putLong(KEY_FAILED_REQUESTS, prefs.getLong(KEY_FAILED_REQUESTS, 0L) + 1L);
        }
        if (latencyMs > 0L) {
            editor.putLong(KEY_TOTAL_LATENCY_MS, prefs.getLong(KEY_TOTAL_LATENCY_MS, 0L) + latencyMs);
            editor.putLong(KEY_LATENCY_COUNT, prefs.getLong(KEY_LATENCY_COUNT, 0L) + 1L);
            editor.putLong(KEY_LAST_LATENCY_MS, latencyMs);
        }
        String key = formatModelKey("gemini_image", model);
        Map<String, ModelUsage> map = loadModelUsageMap();
        ModelUsage entry = map.get(key);
        if (entry == null) {
            entry = new ModelUsage(key);
            map.put(key, entry);
        }
        entry.requests++;
        if (!success) entry.errors++;
        entry.totalLatencyMs += Math.max(0L, latencyMs);
        editor.putString(KEY_MODEL_USAGE, encodeModelUsageMap(map));
        editor.commit();
    }

    public synchronized void reset() {
        prefs.edit().clear().commit();
    }

    public synchronized JSONObject toJSONObject() {
        JSONObject obj = new JSONObject();
        obj.put(KEY_TOTAL_REQUESTS, prefs.getLong(KEY_TOTAL_REQUESTS, 0L));
        obj.put(KEY_SUCCESSFUL_REQUESTS, prefs.getLong(KEY_SUCCESSFUL_REQUESTS, 0L));
        obj.put(KEY_FAILED_REQUESTS, prefs.getLong(KEY_FAILED_REQUESTS, 0L));
        obj.put(KEY_PROMPT_TOKENS, prefs.getLong(KEY_PROMPT_TOKENS, 0L));
        obj.put(KEY_COMPLETION_TOKENS, prefs.getLong(KEY_COMPLETION_TOKENS, 0L));
        obj.put(KEY_THOUGHT_TOKENS, prefs.getLong(KEY_THOUGHT_TOKENS, 0L));
        obj.put(KEY_IMAGES_SENT, prefs.getLong(KEY_IMAGES_SENT, 0L));
        obj.put(KEY_IMAGES_GENERATED, prefs.getLong(KEY_IMAGES_GENERATED, 0L));
        obj.put(KEY_TOOL_CALLS, prefs.getLong(KEY_TOOL_CALLS, 0L));
        obj.put(KEY_TOTAL_LATENCY_MS, prefs.getLong(KEY_TOTAL_LATENCY_MS, 0L));
        obj.put(KEY_LATENCY_COUNT, prefs.getLong(KEY_LATENCY_COUNT, 0L));
        obj.put(KEY_LAST_LATENCY_MS, prefs.getLong(KEY_LAST_LATENCY_MS, 0L));
        obj.put(KEY_LAST_TTFT_MS, prefs.getLong(KEY_LAST_TTFT_MS, 0L));
        obj.put(KEY_EXACT_USAGE_COUNT, prefs.getLong(KEY_EXACT_USAGE_COUNT, 0L));
        obj.put(KEY_MODEL_USAGE, prefs.getString(KEY_MODEL_USAGE, "{}"));
        return obj;
    }

    public synchronized void mergeFromJSONObject(JSONObject obj) {
        if (obj == null) return;
        if (prefs.getLong(KEY_TOTAL_REQUESTS, 0L) > 0L) return;
        SharedPreferences.Editor editor = prefs.edit();
        editor.putLong(KEY_TOTAL_REQUESTS, obj.getLong(KEY_TOTAL_REQUESTS, 0L));
        editor.putLong(KEY_SUCCESSFUL_REQUESTS, obj.getLong(KEY_SUCCESSFUL_REQUESTS, 0L));
        editor.putLong(KEY_FAILED_REQUESTS, obj.getLong(KEY_FAILED_REQUESTS, 0L));
        editor.putLong(KEY_PROMPT_TOKENS, obj.getLong(KEY_PROMPT_TOKENS, 0L));
        editor.putLong(KEY_COMPLETION_TOKENS, obj.getLong(KEY_COMPLETION_TOKENS, 0L));
        editor.putLong(KEY_THOUGHT_TOKENS, obj.getLong(KEY_THOUGHT_TOKENS, 0L));
        editor.putLong(KEY_IMAGES_SENT, obj.getLong(KEY_IMAGES_SENT, 0L));
        editor.putLong(KEY_IMAGES_GENERATED, obj.getLong(KEY_IMAGES_GENERATED, 0L));
        editor.putLong(KEY_TOOL_CALLS, obj.getLong(KEY_TOOL_CALLS, 0L));
        editor.putLong(KEY_TOTAL_LATENCY_MS, obj.getLong(KEY_TOTAL_LATENCY_MS, 0L));
        editor.putLong(KEY_LATENCY_COUNT, obj.getLong(KEY_LATENCY_COUNT, 0L));
        editor.putLong(KEY_LAST_LATENCY_MS, obj.getLong(KEY_LAST_LATENCY_MS, 0L));
        editor.putLong(KEY_LAST_TTFT_MS, obj.getLong(KEY_LAST_TTFT_MS, 0L));
        editor.putLong(KEY_EXACT_USAGE_COUNT, obj.getLong(KEY_EXACT_USAGE_COUNT, 0L));
        String mu = obj.getNullableString(KEY_MODEL_USAGE);
        if (mu != null && mu.length() > 0) {
            editor.putString(KEY_MODEL_USAGE, mu);
        }
        editor.commit();
    }

    public synchronized StorageSnapshot measureStorage(Context context) {
        StorageSnapshot snapshot = new StorageSnapshot();
        ChatManager cm = ChatManager.getInstance();
        List<Chat> chats = cm.getSortedChats();
        snapshot.chatCount = chats.size();
        for (int i = 0; i < chats.size(); i++) {
            Chat chat = chats.get(i);
            cm.ensureMessagesLoaded(context, chat);
            if (chat.getMessages() != null) {
                for (int j = 0; j < chat.getMessages().size(); j++) {
                    Message m = chat.getMessages().get(j);
                    if (m != null && m.getRoleEnum() != io.github.gohoski.numai.model.Role.TOOL) {
                        snapshot.messageCount++;
                    }
                }
            }
        }
        String[] files = context.fileList();
        if (files != null) {
            for (int i = 0; i < files.length; i++) {
                String name = files[i];
                File f = context.getFileStreamPath(name);
                if (f == null || !f.exists()) continue;
                long len = f.length();
                if (name.startsWith("chat_") || "chats.json".equals(name)) {
                    snapshot.chatBytes += len;
                } else if (name.startsWith("img_") || name.startsWith("gemini_")) {
                    snapshot.imageBytes += len;
                    snapshot.imageFiles++;
                } else {
                    snapshot.otherBytes += len;
                }
            }
        }
        return snapshot;
    }

    public synchronized String buildDiagnosticReport(Context context, boolean portuguese) {
        ConfigManager cm = ConfigManager.getInstance(context);
        Config conf = cm.getConfig();
        StorageSnapshot st = measureStorage(context);
        long totalReq = prefs.getLong(KEY_TOTAL_REQUESTS, 0L);
        long okReq = prefs.getLong(KEY_SUCCESSFUL_REQUESTS, 0L);
        long errReq = prefs.getLong(KEY_FAILED_REQUESTS, 0L);
        long promptTok = prefs.getLong(KEY_PROMPT_TOKENS, 0L);
        long outTok = prefs.getLong(KEY_COMPLETION_TOKENS, 0L);
        long thinkTok = prefs.getLong(KEY_THOUGHT_TOKENS, 0L);
        long totalTok = promptTok + outTok + thinkTok;
        long imgsSent = prefs.getLong(KEY_IMAGES_SENT, 0L);
        long imgsGen = prefs.getLong(KEY_IMAGES_GENERATED, 0L);
        long tools = prefs.getLong(KEY_TOOL_CALLS, 0L);
        long latTotal = prefs.getLong(KEY_TOTAL_LATENCY_MS, 0L);
        long latCount = prefs.getLong(KEY_LATENCY_COUNT, 0L);
        long avgLat = latCount > 0 ? latTotal / latCount : 0L;
        long lastLat = prefs.getLong(KEY_LAST_LATENCY_MS, 0L);
        long lastTtft = prefs.getLong(KEY_LAST_TTFT_MS, 0L);

        Runtime rt = Runtime.getRuntime();
        long usedRamMb = Math.max(1L, (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L));
        long maxRamMb = Math.max(1L, rt.maxMemory() / (1024L * 1024L));
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        int wDp = dm != null && dm.density > 0 ? Math.round(dm.widthPixels / dm.density) : 0;
        int hDp = dm != null && dm.density > 0 ? Math.round(dm.heightPixels / dm.density) : 0;
        boolean watchActive = WatchUiHelper.isWatchMode(context, conf.getWatchMode());
        boolean nativeGemini = ApiManager.isGeminiNativeUrl(conf.getBaseUrl());
        boolean hasGoogleKey = cm.getProviderSettings("google_ai_studio").getApiKey().length() > 0;
        boolean mcpConnected = McpConfigManager.getInstance(context).isEnabled()
                && McpConfigManager.getInstance(context).isConnected();
        boolean voiceAvail = WatchUiHelper.isVoiceInputAvailable(context);
        int sdk = Integer.parseInt(Build.VERSION.SDK);

        StringBuilder sb = new StringBuilder();
        if (portuguese) {
            sb.append("=== USO GERAL ===\n");
            sb.append("• Conversas: ").append(st.chatCount)
              .append("  |  Mensagens: ").append(st.messageCount).append("\n");
            sb.append("• Requisições: ").append(totalReq)
              .append(" (✓ ").append(okReq).append(" / ✕ ").append(errReq).append(")\n");
            sb.append("• Fotos enviadas: ").append(imgsSent)
              .append("  |  Imagens geradas: ").append(imgsGen).append("\n");
            sb.append("• Chamadas de ferramentas: ").append(tools).append("\n\n");

            sb.append("=== TOKENS E LATÊNCIA ===\n");
            sb.append("• Total tokens: ").append(totalTok)
              .append(" (Entrada: ").append(promptTok)
              .append(", Saída: ").append(outTok)
              .append(", Raciocínio: ").append(thinkTok).append(")\n");
            sb.append("• Latência média: ").append(formatDuration(avgLat))
              .append("  |  Última: ").append(formatDuration(lastLat)).append("\n");
            if (lastTtft > 0L) {
                sb.append("• Tempo até 1º token (TTFT): ").append(formatDuration(lastTtft)).append("\n");
            }
            sb.append("\n=== TOP MODELOS USADOS ===\n");
            List<ModelUsage> topModels = getTopModels(6);
            if (topModels.isEmpty()) {
                sb.append("• Nenhum modelo registrado ainda.\n");
            } else {
                for (int i = 0; i < topModels.size(); i++) {
                    ModelUsage mu = topModels.get(i);
                    long mTok = mu.promptTokens + mu.completionTokens + mu.thoughtTokens;
                    long mLat = mu.requests > 0 ? mu.totalLatencyMs / mu.requests : 0L;
                    sb.append("• ").append(mu.modelId)
                      .append(": ").append(mu.requests).append("x, ")
                      .append(mTok).append(" tok, ")
                      .append(formatDuration(mLat)).append("\n");
                }
            }

            sb.append("\n=== SMARTWATCH & ARMAZENAMENTO ===\n");
            sb.append("• Android: ").append(Build.VERSION.RELEASE)
              .append(" (API ").append(sdk).append(")\n");
            sb.append("• Tela: ").append(dm != null ? dm.widthPixels + "x" + dm.heightPixels : "?")
              .append(" px (").append(wDp).append("x").append(hDp).append(" dp)")
              .append(watchActive ? " [Modo Watch ATIVO]" : " [Modo Normal]").append("\n");
            sb.append("• Memória RAM app: ").append(usedRamMb).append(" MB / ").append(maxRamMb).append(" MB\n");
            sb.append("• Chats: ").append(formatBytes(st.chatBytes))
              .append("  |  Imagens (").append(st.imageFiles).append("): ").append(formatBytes(st.imageBytes)).append("\n\n");

            sb.append("=== POSSIBILIDADES ATIVAS ===\n");
            sb.append(mark(nativeGemini && hasGoogleKey)).append(" Google AI Studio Nativo (AQ.*/AIza*)\n");
            sb.append(mark(true)).append(" Envio de foto em fila (estilo Claude)\n");
            sb.append(mark(conf.getThinkingModel() != null && conf.getThinkingModel().length() > 0)).append(" Raciocínio profundo + bloco recolhível\n");
            sb.append(mark(true)).append(" Visão multimodal (auto-compressão 1080px)\n");
            sb.append(mark(cm.getGeminiImageApiKey().length() > 0 || hasGoogleKey)).append(" Geração de imagens Gemini\n");
            sb.append(mark(conf.isWebSearchEnabled())).append(" Busca na Web (").append(conf.getSearchEngine()).append(")\n");
            sb.append(mark(conf.isWebFetchEnabled())).append(" Leitura de páginas (Web Fetch)\n");
            sb.append(mark(mcpConnected)).append(" Ferramentas MCP remotas\n");
            sb.append(mark(voiceAvail)).append(" Ditado por voz no relógio\n");
            sb.append(mark(sdk >= 4)).append(" Leitura em voz alta (TTS)\n");
            sb.append(mark(sdk >= 19)).append(" Backup direto no Google Drive (SAF)\n");
        } else {
            sb.append("=== GENERAL USAGE ===\n");
            sb.append("• Chats: ").append(st.chatCount)
              .append("  |  Messages: ").append(st.messageCount).append("\n");
            sb.append("• Requests: ").append(totalReq)
              .append(" (✓ ").append(okReq).append(" / ✕ ").append(errReq).append(")\n");
            sb.append("• Photos sent: ").append(imgsSent)
              .append("  |  Images generated: ").append(imgsGen).append("\n");
            sb.append("• Tool calls: ").append(tools).append("\n\n");

            sb.append("=== TOKENS & LATENCY ===\n");
            sb.append("• Total tokens: ").append(totalTok)
              .append(" (In: ").append(promptTok)
              .append(", Out: ").append(outTok)
              .append(", Thoughts: ").append(thinkTok).append(")\n");
            sb.append("• Avg latency: ").append(formatDuration(avgLat))
              .append("  |  Last: ").append(formatDuration(lastLat)).append("\n");
            if (lastTtft > 0L) {
                sb.append("• Time to 1st token: ").append(formatDuration(lastTtft)).append("\n");
            }
            sb.append("\n=== TOP MODELS ===\n");
            List<ModelUsage> topModels = getTopModels(6);
            if (topModels.isEmpty()) {
                sb.append("• No model calls recorded yet.\n");
            } else {
                for (int i = 0; i < topModels.size(); i++) {
                    ModelUsage mu = topModels.get(i);
                    long mTok = mu.promptTokens + mu.completionTokens + mu.thoughtTokens;
                    long mLat = mu.requests > 0 ? mu.totalLatencyMs / mu.requests : 0L;
                    sb.append("• ").append(mu.modelId)
                      .append(": ").append(mu.requests).append("x, ")
                      .append(mTok).append(" tok, ")
                      .append(formatDuration(mLat)).append("\n");
                }
            }

            sb.append("\n=== SMARTWATCH & STORAGE ===\n");
            sb.append("• Android: ").append(Build.VERSION.RELEASE)
              .append(" (API ").append(sdk).append(")\n");
            sb.append("• Screen: ").append(dm != null ? dm.widthPixels + "x" + dm.heightPixels : "?")
              .append(" px (").append(wDp).append("x").append(hDp).append(" dp)")
              .append(watchActive ? " [Watch Mode ON]" : " [Standard]").append("\n");
            sb.append("• App RAM: ").append(usedRamMb).append(" MB / ").append(maxRamMb).append(" MB\n");
            sb.append("• Chats: ").append(formatBytes(st.chatBytes))
              .append("  |  Images (").append(st.imageFiles).append("): ").append(formatBytes(st.imageBytes)).append("\n\n");

            sb.append("=== ACTIVE POSSIBILITIES ===\n");
            sb.append(mark(nativeGemini && hasGoogleKey)).append(" Native Google AI Studio (AQ.*/AIza*)\n");
            sb.append(mark(true)).append(" Claude-style queued photo send\n");
            sb.append(mark(conf.getThinkingModel() != null && conf.getThinkingModel().length() > 0)).append(" Deep thinking + collapsible box\n");
            sb.append(mark(true)).append(" Vision multimodal (1080px compression)\n");
            sb.append(mark(cm.getGeminiImageApiKey().length() > 0 || hasGoogleKey)).append(" Gemini image generation\n");
            sb.append(mark(conf.isWebSearchEnabled())).append(" Web search (").append(conf.getSearchEngine()).append(")\n");
            sb.append(mark(conf.isWebFetchEnabled())).append(" Web fetch\n");
            sb.append(mark(mcpConnected)).append(" Remote MCP tools\n");
            sb.append(mark(voiceAvail)).append(" Watch voice dictation\n");
            sb.append(mark(sdk >= 4)).append(" Read aloud (TTS)\n");
            sb.append(mark(sdk >= 19)).append(" Direct Google Drive backup (SAF)\n");
        }
        return sb.toString();
    }

    private static String mark(boolean active) {
        return active ? "[✓] " : "[ ] ";
    }

    private static String formatModelKey(String providerId, String model) {
        String m = (model == null || model.trim().length() == 0) ? "unknown" : model.trim();
        if (providerId == null || providerId.trim().length() == 0) return m;
        return providerId.trim() + "/" + m;
    }

    public synchronized List<ModelUsage> getTopModels(int limit) {
        List<ModelUsage> list = new ArrayList<ModelUsage>(loadModelUsageMap().values());
        Collections.sort(list, new Comparator<ModelUsage>() {
            public int compare(ModelUsage a, ModelUsage b) {
                if (b.requests > a.requests) return 1;
                if (b.requests < a.requests) return -1;
                return a.modelId.compareToIgnoreCase(b.modelId);
            }
        });
        if (limit > 0 && list.size() > limit) {
            return new ArrayList<ModelUsage>(list.subList(0, limit));
        }
        return list;
    }

    private Map<String, ModelUsage> loadModelUsageMap() {
        Map<String, ModelUsage> map = new HashMap<String, ModelUsage>();
        String raw = prefs.getString(KEY_MODEL_USAGE, "");
        if (raw == null || raw.trim().length() == 0) return map;
        try {
            JSONObject root = JSON.getObject(raw);
            Enumeration keys = root.keys();
            while (keys.hasMoreElements()) {
                String k = (String) keys.nextElement();
                JSONObject item = root.getNullableObject(k);
                if (item == null) continue;
                ModelUsage mu = new ModelUsage(k);
                mu.requests = item.getLong("r", 0L);
                mu.errors = item.getLong("e", 0L);
                mu.promptTokens = item.getLong("p", 0L);
                mu.completionTokens = item.getLong("c", 0L);
                mu.thoughtTokens = item.getLong("t", 0L);
                mu.totalLatencyMs = item.getLong("l", 0L);
                map.put(k, mu);
            }
        } catch (Exception ignored) {}
        return map;
    }

    private String encodeModelUsageMap(Map<String, ModelUsage> map) {
        List<ModelUsage> list = new ArrayList<ModelUsage>(map.values());
        Collections.sort(list, new Comparator<ModelUsage>() {
            public int compare(ModelUsage a, ModelUsage b) {
                if (b.requests > a.requests) return 1;
                if (b.requests < a.requests) return -1;
                return 0;
            }
        });
        JSONObject root = new JSONObject();
        int cap = Math.min(30, list.size());
        for (int i = 0; i < cap; i++) {
            ModelUsage mu = list.get(i);
            JSONObject item = new JSONObject();
            item.put("r", mu.requests);
            item.put("e", mu.errors);
            item.put("p", mu.promptTokens);
            item.put("c", mu.completionTokens);
            item.put("t", mu.thoughtTokens);
            item.put("l", mu.totalLatencyMs);
            root.put(mu.modelId, item);
        }
        return root.toString();
    }
}
