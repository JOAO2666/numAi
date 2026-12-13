package io.github.gohoski.numai.api;

import java.util.ArrayList;
import java.util.List;

import cc.nnproject.json.JSON;
import cc.nnproject.json.JSONArray;
import cc.nnproject.json.JSONObject;
import io.github.gohoski.numai.model.Message;
import io.github.gohoski.numai.model.ModelInfo;
import io.github.gohoski.numai.model.Role;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class GeminiNativeProtocolTest {
    @Test public void normalizesModelsAndBuildsStreamEndpoint() {
        assertEquals("gemini-2.5-flash", GeminiNativeProtocol.normalizeModelId("models/gemini-2.5-flash"));
        assertEquals("/models/gemini-2.5-flash:streamGenerateContent?alt=sse",
                GeminiNativeProtocol.buildStreamEndpoint("models/gemini-2.5-flash"));
        assertEquals("/models?pageSize=1000&pageToken=abc%2B1",
                GeminiNativeProtocol.buildModelsEndpoint("abc+1"));
    }

    @Test public void filtersGeminiChatModelsOnly() {
        JSONObject flash = JSON.getObject("{\"name\":\"models/gemini-2.5-flash\",\"supportedGenerationMethods\":[\"generateContent\",\"countTokens\"]}");
        JSONObject gemma = JSON.getObject("{\"name\":\"models/gemma-3-27b-it\",\"supportedGenerationMethods\":[\"generateContent\"]}");
        JSONObject embed = JSON.getObject("{\"name\":\"models/text-embedding-004\",\"supportedGenerationMethods\":[\"embedContent\"]}");
        JSONObject imagen = JSON.getObject("{\"name\":\"models/imagen-3.0-generate-002\",\"supportedGenerationMethods\":[\"generateContent\"]}");
        JSONObject tts = JSON.getObject("{\"name\":\"models/gemini-2.5-flash-preview-tts\",\"supportedGenerationMethods\":[\"generateContent\"]}");
        JSONObject imageGen = JSON.getObject("{\"name\":\"models/gemini-3.1-flash-image\",\"supportedGenerationMethods\":[\"generateContent\"]}");

        assertTrue(GeminiNativeProtocol.isChatModel(flash));
        assertTrue(GeminiNativeProtocol.isChatModel(gemma));
        assertFalse(GeminiNativeProtocol.isChatModel(embed));
        assertFalse(GeminiNativeProtocol.isChatModel(imagen));
        assertFalse(GeminiNativeProtocol.isChatModel(tts));
        assertFalse(GeminiNativeProtocol.isChatModel(imageGen));

        ModelInfo info = GeminiNativeProtocol.toModelInfo(flash);
        assertEquals("gemini-2.5-flash", info.getId());
    }

    @Test public void buildsRequestWithSystemImagesThinkingToolsAndSignatures() {
        List<Message> history = new ArrayList<Message>();
        List<String> imgs = new ArrayList<String>();
        imgs.add("photo.jpg");
        history.add(new Message(Role.USER, "Check photo", imgs, null));

        Message assistantTool = new Message(Role.ASSISTANT, "<think>hidden</think>", "gemini-2.5-flash");
        JSONArray calls = new JSONArray();
        JSONObject call = new JSONObject();
        call.put("id", "call_0");
        call.put("type", "function");
        call.put("thought_signature", "sig_xyz");
        JSONObject fn = new JSONObject();
        fn.put("name", "web_search");
        fn.put("arguments", "{\"query\":\"watch\"}");
        call.put("function", fn);
        calls.add(call);
        assistantTool.setToolCalls(calls);
        history.add(assistantTool);

        Message toolResp = new Message(Role.TOOL, "{\"status\":\"success\"}");
        toolResp.setToolCallId("call_0");
        history.add(toolResp);

        JSONArray openAiTools = JSON.getArray("[{\"type\":\"function\",\"function\":{\"name\":\"web_search\",\"description\":\"Search web\",\"parameters\":{\"type\":\"object\",\"$schema\":\"http://json-schema.org/draft-07/schema#\",\"additionalProperties\":false,\"properties\":{\"query\":{\"type\":[\"string\",\"null\"],\"description\":\"Q\"}},\"required\":[\"query\"]}}}]");

        JSONObject req = GeminiNativeProtocol.buildGenerateContentRequest(
                "Be helpful", history, true, openAiTools,
                new GeminiNativeProtocol.ImageDataResolver() {
                    public String resolveDataUrl(String imageRef) {
                        return "data:image/jpeg;base64,AAAA";
                    }
                });

        assertEquals("Be helpful",
                req.getObject("systemInstruction").getArray("parts").getObject(0).getString("text"));
        assertTrue(req.getObject("generationConfig").getObject("thinkingConfig").getBoolean("includeThoughts"));

        JSONArray contents = req.getArray("contents");
        assertEquals(3, contents.size());
        assertEquals("user", contents.getObject(0).getString("role"));
        JSONArray userParts = contents.getObject(0).getArray("parts");
        assertEquals("Check photo", userParts.getObject(0).getString("text"));
        assertEquals("AAAA", userParts.getObject(1).getObject("inlineData").getString("data"));

        assertEquals("model", contents.getObject(1).getString("role"));
        JSONObject fcPart = contents.getObject(1).getArray("parts").getObject(0);
        assertEquals("sig_xyz", fcPart.getString("thoughtSignature"));
        assertEquals("web_search", fcPart.getObject("functionCall").getString("name"));

        assertEquals("user", contents.getObject(2).getString("role"));
        assertEquals("web_search",
                contents.getObject(2).getArray("parts").getObject(0).getObject("functionResponse").getString("name"));

        JSONObject decl = req.getArray("tools").getObject(0).getArray("functionDeclarations").getObject(0);
        JSONObject sanitizedParams = decl.getObject("parameters");
        assertFalse(sanitizedParams.has("$schema"));
        assertFalse(sanitizedParams.has("additionalProperties"));
        assertEquals("string", sanitizedParams.getObject("properties").getObject("query").getString("type"));
    }

    @Test public void parsesNativeGeminiAndOpenAiSseChunks() {
        String geminiJson = "{\"candidates\":[{\"content\":{\"role\":\"model\",\"parts\":[{\"thought\":true,\"text\":\"step 1\"},{\"text\":\"Hello!\"},{\"functionCall\":{\"name\":\"web_search\",\"args\":{\"query\":\"numAi\"}},\"thoughtSignature\":\"sig123\"}]}}],\"usageMetadata\":{\"promptTokenCount\":12,\"candidatesTokenCount\":25,\"thoughtsTokenCount\":8,\"totalTokenCount\":45}}";
        GeminiNativeProtocol.StreamChunk gem = GeminiNativeProtocol.parseSseChunk(geminiJson);
        assertEquals("step 1", gem.reasoning);
        assertEquals("Hello!", gem.content);
        assertEquals(12, gem.promptTokens);
        assertEquals(25, gem.completionTokens);
        assertEquals(8, gem.thoughtTokens);
        assertEquals(1, gem.toolCalls.size());
        assertTrue(gem.toolCalls.get(0).completeArgs);
        assertEquals("sig123", gem.toolCalls.get(0).thoughtSignature);
        assertNotNull(gem.toolCalls.get(0).arguments);

        String openAiJson = "{\"choices\":[{\"delta\":{\"reasoning_content\":\"think\",\"content\":\"ok\",\"tool_calls\":[{\"index\":0,\"id\":\"c1\",\"function\":{\"name\":\"web_fetch\",\"arguments\":\"{\\\"url\\\":\\\"https://x\\\"}\"}}]}}],\"usage\":{\"prompt_tokens\":5,\"completion_tokens\":7,\"total_tokens\":12}}";
        GeminiNativeProtocol.StreamChunk oai = GeminiNativeProtocol.parseSseChunk(openAiJson);
        assertEquals("think", oai.reasoning);
        assertEquals("ok", oai.content);
        assertEquals(5, oai.promptTokens);
        assertEquals(7, oai.completionTokens);
        assertEquals(1, oai.toolCalls.size());
        assertFalse(oai.toolCalls.get(0).completeArgs);
        assertEquals("web_fetch", oai.toolCalls.get(0).name);
    }

    @Test public void detectsGeminiCompatibilityRetries() {
        assertTrue(GeminiNativeProtocol.shouldRetryWithoutTools(400, "FunctionDeclarations are not supported by this model"));
        assertTrue(GeminiNativeProtocol.shouldRetryWithoutThinking(400, "Unknown field thinkingConfig in generationConfig"));
        assertFalse(GeminiNativeProtocol.shouldRetryWithoutTools(401, "API key not valid"));
    }
}
