package io.github.gohoski.numai.api;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;

import cc.nnproject.json.JSON;
import cc.nnproject.json.JSONArray;
import cc.nnproject.json.JSONObject;
import io.github.gohoski.numai.model.Message;
import io.github.gohoski.numai.model.ModelInfo;
import io.github.gohoski.numai.model.Role;
import io.github.gohoski.numai.util.OpenAiDelta;

/**
 * Pure-Java native Google AI Studio (Gemini v1beta REST) protocol builder and
 * unified SSE parser supporting both Native Gemini and OpenAI-compatible streams.
 */
public final class GeminiNativeProtocol {
    private GeminiNativeProtocol() {}

    public interface ImageDataResolver {
        String resolveDataUrl(String imageRef);
    }

    public static final class ParsedToolCall {
        public int index;
        public String id;
        public String name;
        public String arguments = "";
        public boolean completeArgs;
        public String thoughtSignature;
    }

    public static final class StreamChunk {
        public String content;
        public String reasoning;
        public final List<ParsedToolCall> toolCalls = new ArrayList<ParsedToolCall>();
        public int promptTokens = -1;
        public int completionTokens = -1;
        public int thoughtTokens = -1;
        public int totalTokens = -1;
        public String inlineImageData;
        public String inlineImageMimeType;
    }

    public static String normalizeModelId(String model) {
        if (model == null) return "";
        String trimmed = model.trim();
        if (trimmed.startsWith("models/")) {
            trimmed = trimmed.substring("models/".length());
        }
        return trimmed;
    }

    public static String buildStreamEndpoint(String model) {
        return "/models/" + normalizeModelId(model) + ":streamGenerateContent?alt=sse";
    }

    public static String buildModelsEndpoint(String pageToken) {
        String endpoint = "/models?pageSize=1000";
        if (pageToken != null && pageToken.trim().length() > 0) {
            try {
                endpoint += "&pageToken=" + URLEncoder.encode(pageToken.trim(), "UTF-8");
            } catch (UnsupportedEncodingException ignored) {
                endpoint += "&pageToken=" + pageToken.trim();
            }
        }
        return endpoint;
    }

    public static boolean isChatModel(JSONObject model) {
        if (model == null) return false;
        String rawName = model.getNullableString("name");
        if (rawName == null || rawName.trim().length() == 0) return false;

        JSONArray methods = model.getNullableArray("supportedGenerationMethods");
        boolean supportsGenerateContent = false;
        if (methods != null) {
            for (int i = 0; i < methods.size(); i++) {
                if ("generateContent".equalsIgnoreCase(methods.getString(i, ""))) {
                    supportsGenerateContent = true;
                    break;
                }
            }
        }
        if (!supportsGenerateContent) return false;

        String lower = normalizeModelId(rawName).toLowerCase(Locale.US);
        if (lower.length() == 0) return false;
        if (lower.indexOf("embedding") >= 0
                || lower.indexOf("aqa") >= 0
                || lower.indexOf("imagen") >= 0
                || lower.indexOf("veo") >= 0
                || lower.indexOf("-tts") >= 0
                || lower.indexOf("native-audio") >= 0
                || lower.indexOf("lyria") >= 0
                || lower.indexOf("robotics") >= 0
                || lower.indexOf("biscotti") >= 0
                || lower.indexOf("text-bison") >= 0
                || lower.indexOf("chat-bison") >= 0
                || lower.indexOf("-image") >= 0) {
            return false;
        }
        return true;
    }

    public static ModelInfo toModelInfo(JSONObject model) {
        String id = model == null ? "" : normalizeModelId(model.getNullableString("name"));
        return new ModelInfo(id, "0", "0", null, null);
    }

    public static JSONObject buildGenerateContentRequest(
            String systemPrompt,
            List<Message> rawMessages,
            boolean thinking,
            JSONArray openAiTools,
            ImageDataResolver imageResolver) {
        JSONObject body = new JSONObject();

        if (systemPrompt != null && systemPrompt.trim().length() > 0) {
            JSONObject sysPart = new JSONObject();
            sysPart.put("text", systemPrompt.trim());
            JSONArray sysParts = new JSONArray();
            sysParts.add(sysPart);
            JSONObject systemInstruction = new JSONObject();
            systemInstruction.put("parts", sysParts);
            body.put("systemInstruction", systemInstruction);
        }

        JSONArray rawContents = new JSONArray();
        if (rawMessages != null) {
            int size = rawMessages.size();
            for (int i = 0; i < size; i++) {
                Message message = rawMessages.get(i);
                if (message == null) continue;
                Role role = message.getRoleEnum();
                if (role == Role.TOOL || role == Role.SYSTEM) {
                    continue;
                }

                if (role == Role.ASSISTANT && message.getToolCalls() != null && message.getToolCalls().size() > 0) {
                    List<Message> followingTools = new ArrayList<Message>();
                    for (int j = i + 1; j < size; j++) {
                        Message next = rawMessages.get(j);
                        if (next != null && next.getRoleEnum() == Role.TOOL) {
                            followingTools.add(next);
                        } else {
                            break;
                        }
                    }

                    JSONArray origCalls = message.getToolCalls();
                    JSONArray modelParts = new JSONArray();
                    String visibleAssistantText = stripThinkingBlocks(message.getContent());
                    if (visibleAssistantText.length() > 0) {
                        JSONObject textPart = new JSONObject();
                        textPart.put("text", visibleAssistantText);
                        modelParts.add(textPart);
                    }

                    JSONArray responseParts = new JSONArray();
                    for (int k = 0; k < origCalls.size(); k++) {
                        try {
                            JSONObject tc = origCalls.getObject(k);
                            if (tc == null) continue;
                            String callId = tc.getNullableString("id");
                            JSONObject fn = tc.getNullableObject("function");
                            if (fn == null) continue;
                            String fnName = fn.getNullableString("name");
                            if (fnName == null || fnName.length() == 0) continue;

                            Message matchedTool = null;
                            if (callId != null) {
                                for (int m = 0; m < followingTools.size(); m++) {
                                    Message tm = followingTools.get(m);
                                    if (callId.equals(tm.getToolCallId())) {
                                        matchedTool = tm;
                                        break;
                                    }
                                }
                            }
                            if (matchedTool == null && k < followingTools.size()) {
                                matchedTool = followingTools.get(k);
                            }
                            if (matchedTool == null) continue;

                            JSONObject functionCallObj = new JSONObject();
                            functionCallObj.put("name", fnName);
                            functionCallObj.put("args", parseArgsObject(fn.getNullableString("arguments")));

                            JSONObject fcPart = new JSONObject();
                            fcPart.put("functionCall", functionCallObj);
                            String sig = tc.getNullableString("thought_signature");
                            if (sig == null || sig.length() == 0) {
                                sig = tc.getNullableString("thoughtSignature");
                            }
                            if (sig != null && sig.length() > 0) {
                                fcPart.put("thoughtSignature", sig);
                            }
                            modelParts.add(fcPart);

                            JSONObject functionRespObj = new JSONObject();
                            functionRespObj.put("name", fnName);
                            functionRespObj.put("response", wrapToolResultObject(matchedTool.getContent()));

                            JSONObject frPart = new JSONObject();
                            frPart.put("functionResponse", functionRespObj);
                            responseParts.add(frPart);
                        } catch (Exception ignored) {}
                    }

                    if (responseParts.size() > 0) {
                        appendTurn(rawContents, "model", modelParts);
                        appendTurn(rawContents, "user", responseParts);
                    } else if (visibleAssistantText.length() > 0) {
                        JSONArray fallbackParts = new JSONArray();
                        JSONObject textPart = new JSONObject();
                        textPart.put("text", visibleAssistantText);
                        fallbackParts.add(textPart);
                        appendTurn(rawContents, "model", fallbackParts);
                    }
                } else if (role == Role.ASSISTANT) {
                    String visibleText = stripThinkingBlocks(message.getContent());
                    if (visibleText.length() > 0) {
                        JSONArray parts = new JSONArray();
                        JSONObject textPart = new JSONObject();
                        textPart.put("text", visibleText);
                        parts.add(textPart);
                        appendTurn(rawContents, "model", parts);
                    }
                } else {
                    JSONArray parts = new JSONArray();
                    String userText = message.getContent();
                    if (userText != null && userText.length() > 0) {
                        JSONObject textPart = new JSONObject();
                        textPart.put("text", userText);
                        parts.add(textPart);
                    }
                    List<String> inputImages = message.getInputImages();
                    if (inputImages != null && !inputImages.isEmpty()) {
                        for (int k = 0; k < inputImages.size(); k++) {
                            String imageRef = inputImages.get(k);
                            String dataUrl = imageResolver != null ?
                                    imageResolver.resolveDataUrl(imageRef) : imageRef;
                            if (dataUrl == null || dataUrl.length() == 0) continue;
                            JSONObject inlineData = buildInlineDataFromDataUrl(dataUrl);
                            if (inlineData != null) {
                                JSONObject imgPart = new JSONObject();
                                imgPart.put("inlineData", inlineData);
                                parts.add(imgPart);
                            }
                        }
                    }
                    if (parts.size() > 0) {
                        appendTurn(rawContents, "user", parts);
                    }
                }
            }
        }
        body.put("contents", normalizeTurns(rawContents));

        if (openAiTools != null && openAiTools.size() > 0) {
            JSONArray declarations = new JSONArray();
            for (int i = 0; i < openAiTools.size(); i++) {
                JSONObject tool = openAiTools.getObject(i, null);
                if (tool == null) continue;
                JSONObject fn = tool.getNullableObject("function");
                if (fn == null) continue;
                String name = fn.getNullableString("name");
                if (name == null || name.length() == 0) continue;

                JSONObject decl = new JSONObject();
                decl.put("name", name);
                String desc = fn.getNullableString("description");
                if (desc != null && desc.length() > 0) {
                    decl.put("description", desc);
                }
                JSONObject params = fn.getNullableObject("parameters");
                if (params != null) {
                    JSONObject sanitized = sanitizeSchemaForGemini(params);
                    if (sanitized != null && sanitized.size() > 0) {
                        decl.put("parameters", sanitized);
                    }
                }
                declarations.add(decl);
            }
            if (declarations.size() > 0) {
                JSONObject toolEntry = new JSONObject();
                toolEntry.put("functionDeclarations", declarations);
                JSONArray toolsArray = new JSONArray();
                toolsArray.add(toolEntry);
                body.put("tools", toolsArray);
            }
        }

        if (thinking) {
            JSONObject thinkingConfig = new JSONObject();
            thinkingConfig.put("includeThoughts", true);
            JSONObject generationConfig = new JSONObject();
            generationConfig.put("thinkingConfig", thinkingConfig);
            body.put("generationConfig", generationConfig);
        }

        return body;
    }

    public static JSONObject sanitizeSchemaForGemini(JSONObject schema) {
        if (schema == null) return null;
        JSONObject clean = new JSONObject();

        Object typeVal = schema.getNullable("type");
        if (typeVal instanceof String) {
            clean.put("type", (String) typeVal);
        } else if (typeVal instanceof JSONArray) {
            JSONArray typeArr = (JSONArray) typeVal;
            for (int i = 0; i < typeArr.size(); i++) {
                String candidate = typeArr.getString(i, "");
                if (candidate.length() > 0 && !"null".equalsIgnoreCase(candidate)) {
                    clean.put("type", candidate);
                    break;
                }
            }
        }

        String desc = schema.getNullableString("description");
        if (desc != null && desc.length() > 0) {
            clean.put("description", desc);
        }

        JSONArray enumArr = schema.getNullableArray("enum");
        if (enumArr != null && enumArr.size() > 0) {
            clean.put("enum", enumArr);
        }

        JSONArray reqArr = schema.getNullableArray("required");
        if (reqArr != null && reqArr.size() > 0) {
            clean.put("required", reqArr);
        }

        JSONObject props = schema.getNullableObject("properties");
        if (props != null) {
            JSONObject cleanProps = new JSONObject();
            Enumeration keys = props.keys();
            while (keys.hasMoreElements()) {
                String key = (String) keys.nextElement();
                JSONObject propObj = props.getNullableObject(key);
                if (propObj != null) {
                    JSONObject cleanProp = sanitizeSchemaForGemini(propObj);
                    if (cleanProp != null) {
                        cleanProps.put(key, cleanProp);
                    }
                }
            }
            if (cleanProps.size() > 0) {
                clean.put("properties", cleanProps);
            }
        }

        JSONObject items = schema.getNullableObject("items");
        if (items != null) {
            JSONObject cleanItems = sanitizeSchemaForGemini(items);
            if (cleanItems != null) {
                clean.put("items", cleanItems);
            }
        }

        return clean;
    }

    public static boolean shouldRetryWithoutTools(int statusCode, String errorBody) {
        if (statusCode != 400 && statusCode != 404 && statusCode != 422) return false;
        String error = errorBody == null ? "" : errorBody.toLowerCase(Locale.US);
        boolean mentionsTools = error.indexOf("tool") >= 0
                || error.indexOf("function") >= 0
                || error.indexOf("functiondeclarations") >= 0;
        boolean rejected = error.indexOf("support") >= 0
                || error.indexOf("invalid") >= 0
                || error.indexOf("unknown") >= 0
                || error.indexOf("unrecognized") >= 0
                || error.indexOf("not allowed") >= 0
                || error.indexOf("not enabled") >= 0
                || error.indexOf("not available") >= 0;
        return mentionsTools && rejected;
    }

    public static boolean shouldRetryWithoutThinking(int statusCode, String errorBody) {
        if (statusCode != 400 && statusCode != 404 && statusCode != 422) return false;
        String error = errorBody == null ? "" : errorBody.toLowerCase(Locale.US);
        boolean mentionsThinking = error.indexOf("thinking") >= 0
                || error.indexOf("thinkingconfig") >= 0
                || error.indexOf("includethoughts") >= 0
                || error.indexOf("thought") >= 0;
        boolean rejected = error.indexOf("support") >= 0
                || error.indexOf("invalid") >= 0
                || error.indexOf("unknown") >= 0
                || error.indexOf("unrecognized") >= 0
                || error.indexOf("not allowed") >= 0
                || error.indexOf("not enabled") >= 0
                || error.indexOf("not available") >= 0;
        return mentionsThinking && rejected;
    }

    public static StreamChunk parseSseChunk(String jsonData) {
        StreamChunk chunk = new StreamChunk();
        if (jsonData == null || jsonData.trim().length() == 0) return chunk;
        JSONObject root = JSON.getObject(jsonData);
        if (root == null) return chunk;

        if (root.has("candidates") || root.has("usageMetadata")) {
            parseGeminiChunk(root, chunk);
        }
        if (root.has("choices") || root.has("usage")) {
            parseOpenAiChunk(root, chunk);
        }
        return chunk;
    }

    private static void parseGeminiChunk(JSONObject root, StreamChunk chunk) {
        JSONArray candidates = root.getNullableArray("candidates");
        if (candidates != null && candidates.size() > 0) {
            JSONObject candidate = candidates.getObject(0, null);
            JSONObject contentObj = candidate == null ? null : candidate.getNullableObject("content");
            JSONArray parts = contentObj == null ? null : contentObj.getNullableArray("parts");
            if (parts != null) {
                StringBuilder textBuf = new StringBuilder();
                StringBuilder thinkBuf = new StringBuilder();
                for (int i = 0; i < parts.size(); i++) {
                    JSONObject part = parts.getObject(i, null);
                    if (part == null) continue;
                    boolean isThought = part.getBoolean("thought", false);
                    String text = part.getNullableString("text");
                    if (text != null && text.length() > 0) {
                        if (isThought) {
                            thinkBuf.append(text);
                        } else {
                            textBuf.append(text);
                        }
                    }

                    JSONObject functionCall = part.getNullableObject("functionCall");
                    if (functionCall != null) {
                        ParsedToolCall call = new ParsedToolCall();
                        call.index = chunk.toolCalls.size();
                        call.id = functionCall.getNullableString("id");
                        call.name = functionCall.getNullableString("name");
                        JSONObject argsObj = functionCall.getNullableObject("args");
                        call.arguments = argsObj != null ? argsObj.build() : "{}";
                        call.completeArgs = true;
                        call.thoughtSignature = part.getNullableString("thoughtSignature");
                        if (call.thoughtSignature == null) {
                            call.thoughtSignature = part.getNullableString("thought_signature");
                        }
                        chunk.toolCalls.add(call);
                    }

                    JSONObject inlineData = part.getNullableObject("inlineData");
                    if (inlineData == null) inlineData = part.getNullableObject("inline_data");
                    if (inlineData != null) {
                        String data = inlineData.getNullableString("data");
                        if (data != null && data.length() > 0) {
                            chunk.inlineImageData = data;
                            String mime = inlineData.getNullableString("mimeType");
                            if (mime == null) mime = inlineData.getNullableString("mime_type");
                            chunk.inlineImageMimeType = (mime != null && mime.length() > 0) ?
                                    mime : "image/jpeg";
                        }
                    }
                }
                if (textBuf.length() > 0) chunk.content = textBuf.toString();
                if (thinkBuf.length() > 0) chunk.reasoning = thinkBuf.toString();
            }
        }

        JSONObject usage = root.getNullableObject("usageMetadata");
        if (usage != null) {
            if (usage.has("promptTokenCount")) {
                chunk.promptTokens = usage.getInt("promptTokenCount", -1);
            }
            if (usage.has("candidatesTokenCount")) {
                chunk.completionTokens = usage.getInt("candidatesTokenCount", -1);
            }
            if (usage.has("thoughtsTokenCount")) {
                chunk.thoughtTokens = usage.getInt("thoughtsTokenCount", -1);
            }
            if (usage.has("totalTokenCount")) {
                chunk.totalTokens = usage.getInt("totalTokenCount", -1);
            }
        }
    }

    private static void parseOpenAiChunk(JSONObject root, StreamChunk chunk) {
        JSONArray choices = root.getNullableArray("choices");
        if (choices != null && choices.size() > 0) {
            JSONObject choice = choices.getObject(0, null);
            JSONObject delta = choice == null ? null : choice.getNullableObject("delta");
            if (delta != null) {
                String reasoning = OpenAiDelta.text(delta, "reasoning");
                if (reasoning == null) reasoning = OpenAiDelta.text(delta, "reasoning_content");
                if (reasoning != null && reasoning.length() > 0) {
                    chunk.reasoning = reasoning;
                }
                String text = OpenAiDelta.text(delta, "content");
                if (text != null) {
                    chunk.content = text;
                }

                JSONArray toolCalls = delta.getNullableArray("tool_calls");
                if (toolCalls != null) {
                    for (int i = 0; i < toolCalls.size(); i++) {
                        JSONObject item = toolCalls.getObject(i, null);
                        if (item == null) continue;
                        ParsedToolCall call = new ParsedToolCall();
                        call.index = item.getInt("index", 0);
                        call.id = item.getNullableString("id");
                        JSONObject function = item.getNullableObject("function");
                        if (function != null) {
                            call.name = function.getNullableString("name");
                            String args = function.getNullableString("arguments");
                            call.arguments = args != null ? args : "";
                        }
                        call.completeArgs = false;
                        chunk.toolCalls.add(call);
                    }
                }
            }
        }

        JSONObject usage = root.getNullableObject("usage");
        if (usage != null) {
            if (usage.has("prompt_tokens")) {
                chunk.promptTokens = usage.getInt("prompt_tokens", -1);
            }
            if (usage.has("completion_tokens")) {
                chunk.completionTokens = usage.getInt("completion_tokens", -1);
            }
            if (usage.has("total_tokens")) {
                chunk.totalTokens = usage.getInt("total_tokens", -1);
            }
            JSONObject details = usage.getNullableObject("completion_tokens_details");
            if (details != null && details.has("reasoning_tokens")) {
                chunk.thoughtTokens = details.getInt("reasoning_tokens", -1);
            }
        }
    }

    static String stripThinkingBlocks(String content) {
        if (content == null || content.length() == 0) return "";
        String text = content;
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
        return text.trim();
    }

    private static JSONObject parseArgsObject(String rawArgs) {
        if (rawArgs == null || rawArgs.trim().length() == 0) {
            return new JSONObject();
        }
        try {
            JSONObject parsed = JSON.getObject(rawArgs);
            return parsed != null ? parsed : new JSONObject();
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }

    private static JSONObject wrapToolResultObject(String toolContent) {
        if (toolContent != null && toolContent.trim().startsWith("{")) {
            try {
                JSONObject obj = JSON.getObject(toolContent);
                if (obj != null) return obj;
            } catch (Exception ignored) {}
        }
        JSONObject wrapper = new JSONObject();
        wrapper.put("result", toolContent == null ? "" : toolContent);
        return wrapper;
    }

    private static JSONObject buildInlineDataFromDataUrl(String dataUrl) {
        String mimeType = "image/jpeg";
        String rawBase64 = dataUrl;
        if (dataUrl.startsWith("data:")) {
            int comma = dataUrl.indexOf(',');
            if (comma < 0) return null;
            String meta = dataUrl.substring(5, comma);
            int semi = meta.indexOf(';');
            if (semi > 0) {
                mimeType = meta.substring(0, semi);
            } else if (meta.length() > 0 && meta.indexOf('/') > 0) {
                mimeType = meta;
            }
            rawBase64 = dataUrl.substring(comma + 1);
        }
        if (rawBase64 == null || rawBase64.length() == 0) return null;
        JSONObject inlineData = new JSONObject();
        inlineData.put("mimeType", mimeType);
        inlineData.put("data", rawBase64);
        return inlineData;
    }

    private static void appendTurn(JSONArray contents, String role, JSONArray parts) {
        if (parts == null || parts.size() == 0) return;
        JSONObject turn = new JSONObject();
        turn.put("role", role);
        turn.put("parts", parts);
        contents.add(turn);
    }

    private static JSONArray normalizeTurns(JSONArray rawContents) {
        JSONArray normalized = new JSONArray();
        if (rawContents == null) return normalized;
        JSONObject lastTurn = null;
        String lastRole = null;
        for (int i = 0; i < rawContents.size(); i++) {
            JSONObject turn = rawContents.getObject(i, null);
            if (turn == null) continue;
            String role = turn.getNullableString("role");
            JSONArray parts = turn.getNullableArray("parts");
            if (role == null || parts == null || parts.size() == 0) continue;
            if (role.equals(lastRole) && lastTurn != null) {
                JSONArray existingParts = lastTurn.getNullableArray("parts");
                if (existingParts != null) {
                    for (int p = 0; p < parts.size(); p++) {
                        existingParts.add(parts.get(p, null));
                    }
                    continue;
                }
            }
            normalized.add(turn);
            lastTurn = turn;
            lastRole = role;
        }
        return normalized;
    }
}
