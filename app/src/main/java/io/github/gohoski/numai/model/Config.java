package io.github.gohoski.numai.model;

public class Config {
    private String baseUrl;
    private String apiKey;
    private String chatModel;
    private String thinkingModel;
    private boolean shrinkThink;
    private String systemPrompt;
    private int updateDelay;
    private boolean webSearchEnabled;
    private boolean webFetchEnabled;
    private boolean disableToolsWithImage;
    private String searchEngine;
    private String responseStyle;
    private int watchMode;
    private boolean autoCollapseThinking;

    public Config() {
        this.responseStyle = "normal";
        this.watchMode = 0;
        this.autoCollapseThinking = true;
    }

    public Config(String baseUrl, String apiKey, String chatModel, String thinkingModel, boolean shrinkThink, String systemPrompt, int updateDelay) {
        this(baseUrl, apiKey, chatModel, thinkingModel, shrinkThink, systemPrompt, updateDelay, false, "bing", true, true, "normal", 0, true);
    }

    public Config(String baseUrl, String apiKey, String chatModel, String thinkingModel, boolean shrinkThink, String systemPrompt, int updateDelay, boolean webSearchEnabled, String searchEngine, boolean webFetchEnabled, boolean disableToolsWithImage) {
        this(baseUrl, apiKey, chatModel, thinkingModel, shrinkThink, systemPrompt, updateDelay, webSearchEnabled, searchEngine, webFetchEnabled, disableToolsWithImage, "normal", 0, true);
    }

    public Config(String baseUrl, String apiKey, String chatModel, String thinkingModel, boolean shrinkThink, String systemPrompt, int updateDelay, boolean webSearchEnabled, String searchEngine, boolean webFetchEnabled, boolean disableToolsWithImage, String responseStyle, int watchMode, boolean autoCollapseThinking) {
        this.baseUrl = baseUrl;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.chatModel = chatModel;
        this.thinkingModel = thinkingModel;
        this.shrinkThink = shrinkThink;
        this.systemPrompt = systemPrompt;
        this.updateDelay = updateDelay;
        this.webSearchEnabled = webSearchEnabled;
        this.searchEngine = searchEngine;
        this.webFetchEnabled = webFetchEnabled;
        this.disableToolsWithImage = disableToolsWithImage;
        this.responseStyle = (responseStyle == null || responseStyle.trim().length() == 0) ? "normal" : responseStyle.trim();
        this.watchMode = watchMode;
        this.autoCollapseThinking = autoCollapseThinking;
    }

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }

    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey == null ? "" : apiKey.trim(); }

    public String getChatModel() { return chatModel; }
    public void setChatModel(String chatModel) { this.chatModel = chatModel; }

    public String getThinkingModel() { return thinkingModel; }
    public void setThinkingModel(String thinkingModel) { this.thinkingModel = thinkingModel; }

    public boolean getShrinkThink() { return shrinkThink; }
    public void setShrinkThink(boolean shrinkThink) { this.shrinkThink = shrinkThink; }

    public String getSystemPrompt() { return systemPrompt; }
    public void setSystemPrompt(String systemPrompt) { this.systemPrompt = systemPrompt; }

    public int getUpdateDelay() { return updateDelay; }
    public void setUpdateDelay(int updateDelay) { this.updateDelay = updateDelay; }

    public boolean isWebSearchEnabled() { return webSearchEnabled; }
    public void setWebSearchEnabled(boolean webSearchEnabled) { this.webSearchEnabled = webSearchEnabled; }

    public boolean isWebFetchEnabled() { return webFetchEnabled; }
    public void setWebFetchEnabled(boolean webFetchEnabled) { this.webFetchEnabled = webFetchEnabled; }

    public boolean isDisableToolsWithImage() { return disableToolsWithImage; }
    public void setDisableToolsWithImage(boolean disableToolsWithImage) { this.disableToolsWithImage = disableToolsWithImage; }

    public String getSearchEngine() { return searchEngine; }
    public void setSearchEngine(String searchEngine) { this.searchEngine = searchEngine; }

    public String getResponseStyle() { return responseStyle == null ? "normal" : responseStyle; }
    public void setResponseStyle(String responseStyle) {
        this.responseStyle = (responseStyle == null || responseStyle.trim().length() == 0) ? "normal" : responseStyle.trim();
    }

    public int getWatchMode() { return watchMode; }
    public void setWatchMode(int watchMode) { this.watchMode = watchMode; }

    public boolean isAutoCollapseThinking() { return autoCollapseThinking; }
    public void setAutoCollapseThinking(boolean autoCollapseThinking) { this.autoCollapseThinking = autoCollapseThinking; }

    public boolean isValid() {
        return baseUrl != null && baseUrl.trim().length() != 0 &&
                apiKey != null && apiKey.trim().length() != 0 &&
                chatModel != null && chatModel.trim().length() != 0;
    }
}
