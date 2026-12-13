package io.github.gohoski.numai.util;

import java.util.Arrays;
import java.util.List;

public class ModelSelector {
    private static final List<String> CHAT_MODELS = Arrays.asList(
            "deepseek-v3.2", "gemma4:", "deepseek-v4-flash-free", "deepseek-v4-flash-0731", "deepseek-v4-flash", "qwen3.8", "qwen3.7", "qwen3.6", "qwen3.5", "gemini-3.5-flash-lite", "gemini-3.6-flash", "gemini-3.5-flash", "gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash", "gpt-5.6-luna", "gpt-5.6"
    );
    private static final List<String> THINKING_MODELS = Arrays.asList(
            "gemma4:", "deepseek-v4-flash-free", "deepseek-v4-flash-0731", "deepseek-v4-flash", "qwen3.8", "qwen3.7", "qwen3.6", "qwen3.5", "gemini-3.6-flash", "gemini-3.5-flash", "gemini-2.5-pro", "gemini-2.5-flash", "gpt-5.6-luna", "gpt-5.6", "ling-3.0-flash", "step-3.7-flash"
    );

    public static String selectChatModel(List<String> availableModels) {
        return selectPreferredModel(availableModels, CHAT_MODELS);
    }

    public static String selectThinkingModel(List<String> availableModels) {
        return selectPreferredModel(availableModels, THINKING_MODELS);
    }

    private static String selectPreferredModel(List<String> availableModels, List<String> prefModels) {
        if (availableModels == null || availableModels.size() == 0) {
            return null;
        }
        if (prefModels == null || prefModels.size() == 0) {
            return availableModels.get(0);
        }

        for (String prefModel : prefModels) {
            for (String availableModel : availableModels) {
                if (availableModel != null && prefModel != null &&
                        availableModel.toLowerCase().contains(prefModel)) {
                    return availableModel;
                }
            }
        }

        return availableModels.get(0);
    }
}
