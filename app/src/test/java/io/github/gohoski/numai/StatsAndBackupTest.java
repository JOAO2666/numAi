package io.github.gohoski.numai;

import java.util.ArrayList;
import java.util.List;

import cc.nnproject.json.JSONObject;
import io.github.gohoski.numai.data.BackupManager;
import io.github.gohoski.numai.data.StatsManager;
import io.github.gohoski.numai.model.Chat;
import io.github.gohoski.numai.model.Message;
import io.github.gohoski.numai.model.Role;
import io.github.gohoski.numai.util.WatchUiHelper;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StatsAndBackupTest {
    @Test public void estimatesTokensAndFormatsMetrics() {
        assertEquals(0, StatsManager.estimateTokens(""));
        assertEquals(1, StatsManager.estimateTokens("hi"));
        assertEquals(3, StatsManager.estimateTokens("hello world!"));
        assertEquals("512 B", StatsManager.formatBytes(512L));
        assertEquals("2.0 KB", StatsManager.formatBytes(2048L));
        assertEquals("1.5s", StatsManager.formatDuration(1500L));
    }

    @Test public void detectsCompactSmartwatchScreens() {
        assertTrue(WatchUiHelper.isCompactScreen(240, 240));
        assertTrue(WatchUiHelper.isCompactScreen(320, 320));
        assertTrue(WatchUiHelper.isCompactScreen(340, 340));
        assertFalse(WatchUiHelper.isCompactScreen(412, 915));
        assertFalse(WatchUiHelper.isCompactScreen(390, 844));
    }

    @Test public void backupJsonRoundTripsChatsAndSettings() throws Exception {
        List<Chat> chats = new ArrayList<Chat>();
        Chat chat = new Chat("c1", "Watch Query", 1700000000L);
        Message user = new Message(Role.USER, "Hi Gemini");
        Message bot = new Message(Role.ASSISTANT, "<think>plan</think>Hello!", "gemini-2.5-flash");
        bot.setLatencyMs(1250L);
        bot.setCompletionTokens(18);
        chat.getMessages().add(user);
        chat.getMessages().add(bot);
        chats.add(chat);

        JSONObject settings = new JSONObject();
        settings.put("responseStyle", "concise");
        JSONObject stats = new JSONObject();
        stats.put("totalRequests", 1L);

        String json = BackupManager.buildBackupJson(chats, settings, stats, "2.1.0");
        BackupManager.BackupPayload payload = BackupManager.parseBackupJson(json);
        assertEquals("numai_backup_v1", payload.format);
        assertEquals("2.1.0", payload.version);
        assertEquals(1, payload.chats.size());
        assertEquals("Watch Query", payload.chats.get(0).getTitle());
        assertEquals(2, payload.chats.get(0).getMessages().size());
        assertEquals(1250L, payload.chats.get(0).getMessages().get(1).getLatencyMs());
        assertEquals("concise", payload.settings.getString("responseStyle"));

        String md = BackupManager.exportChatMarkdown(chat);
        assertTrue(md.contains("# Watch Query"));
        assertTrue(md.contains("Hi Gemini"));
        assertTrue(md.contains("Hello!"));
    }
}
