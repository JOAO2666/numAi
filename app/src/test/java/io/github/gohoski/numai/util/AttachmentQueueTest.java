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
        AttachmentQueue.Slot s1 = queue.beginLoading("img_1.jpg", "content://media/1");
        AttachmentQueue.Slot s2 = queue.beginLoading("img_2.jpg", "content://media/2");

        assertEquals(2, queue.getLoadingCount());
        assertEquals(2, queue.getTotalActiveCount());
        assertTrue(queue.isSourceLoading("content://media/1"));
        assertEquals(1, queue.getSelectionOrder("content://media/1"));
        assertEquals(2, queue.getSelectionOrder("content://media/2"));

        queue.armQueuedSend("Analyze these", true);
        assertTrue(queue.isSendQueued());
        assertNull(queue.pollReadyToDispatch());

        queue.markReady(s1);
        assertFalse(queue.isSourceLoading("content://media/1"));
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

    @Test public void cancellingSlowPhotoUnblocksQueuedSendAndRenumbers() {
        AttachmentQueue queue = new AttachmentQueue();
        AttachmentQueue.Slot fast = queue.beginLoading("fast.jpg", "content://media/10");
        AttachmentQueue.Slot slow = queue.beginLoading("slow.jpg", "content://media/20");
        AttachmentQueue.Slot third = queue.beginLoading("third.jpg", "content://media/30");
        queue.markReady(fast);
        queue.markReady(third);

        assertEquals(1, queue.getSelectionOrder("content://media/10"));
        assertEquals(2, queue.getSelectionOrder("content://media/20"));
        assertEquals(3, queue.getSelectionOrder("content://media/30"));

        queue.armQueuedSend("Hello", false);
        assertNull(queue.pollReadyToDispatch());

        queue.cancelSlot(slow);
        assertNull(queue.findSlotBySourceKey("content://media/20"));
        assertEquals(0, queue.getSelectionOrder("content://media/20"));
        assertEquals(2, queue.getSelectionOrder("content://media/30"));
        assertEquals(2, queue.getTotalActiveCount());

        AttachmentQueue.QueuedSend ready = queue.pollReadyToDispatch();
        assertNotNull(ready);
        assertEquals(2, queue.consumeReadyFiles().size());
    }

    @Test public void cancellingQueuedSendRestoresDraftText() {
        AttachmentQueue queue = new AttachmentQueue();
        queue.beginLoading("img.jpg");
        queue.armQueuedSend("My draft text", false);
        AttachmentQueue.QueuedSend cancelled = queue.cancelQueuedSend();
        assertNotNull(cancelled);
        assertEquals("My draft text", cancelled.text);
        assertFalse(queue.isSendQueued());
    }
}
