package io.github.gohoski.numai.util;

import java.util.List;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AttachmentQueueTest {
    @Test public void queuesSendWhilePhotosLoadAndFlushesWhenLastCompletes() {
        AttachmentQueue queue = new AttachmentQueue();
        AttachmentQueue.Slot s1 = queue.beginLoading("img_1.jpg");
        AttachmentQueue.Slot s2 = queue.beginLoading("img_2.jpg");

        assertEquals(2, queue.getLoadingCount());
        queue.armQueuedSend("Analyze these", false, true);
        assertTrue(queue.isSendQueued());
        assertNull(queue.pollReadyToDispatch());

        queue.markReady(s1);
        assertEquals(1, queue.getLoadingCount());
        assertNull(queue.pollReadyToDispatch());

        queue.markReady(s2);
        assertEquals(0, queue.getLoadingCount());
        AttachmentQueue.QueuedSend ready = queue.pollReadyToDispatch();
        assertNotNull(ready);
        assertEquals("Analyze these", ready.text);
        assertTrue(ready.thinking);
        assertFalse(queue.isSendQueued());

        List<String> files = queue.consumeReadyFiles();
        assertEquals(2, files.size());
        assertEquals("img_1.jpg", files.get(0));
        assertEquals("img_2.jpg", files.get(1));
    }

    @Test public void cancellingSlowPhotoUnblocksQueuedSend() {
        AttachmentQueue queue = new AttachmentQueue();
        AttachmentQueue.Slot fast = queue.beginLoading("fast.jpg");
        AttachmentQueue.Slot slow = queue.beginLoading("slow.jpg");
        queue.markReady(fast);

        queue.armQueuedSend("Hello", false, false);
        assertNull(queue.pollReadyToDispatch());

        queue.cancelSlot(slow);
        AttachmentQueue.QueuedSend ready = queue.pollReadyToDispatch();
        assertNotNull(ready);
        assertEquals(1, queue.consumeReadyFiles().size());
    }

    @Test public void cancellingQueuedSendRestoresDraftText() {
        AttachmentQueue queue = new AttachmentQueue();
        queue.beginLoading("img.jpg");
        queue.armQueuedSend("My draft text", true, false);
        AttachmentQueue.QueuedSend cancelled = queue.cancelQueuedSend();
        assertNotNull(cancelled);
        assertEquals("My draft text", cancelled.text);
        assertTrue(cancelled.generateImage);
        assertFalse(queue.isSendQueued());
    }
}
