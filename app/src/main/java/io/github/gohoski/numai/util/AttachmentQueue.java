package io.github.gohoski.numai.util;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java manager for asynchronous image attachment loading,
 * DeepSeek-style source URI selection ordering, and Claude-style
 * queued sending while photos finish compressing.
 */
public class AttachmentQueue {
    public static final class Slot {
        public final int id;
        public final String fileName;
        public final String sourceKey;
        public boolean finished;
        public boolean failed;
        public boolean cancelled;

        Slot(int id, String fileName, String sourceKey) {
            this.id = id;
            this.fileName = fileName;
            this.sourceKey = sourceKey;
        }
    }

    public static final class QueuedSend {
        public final String text;
        public final boolean thinking;

        QueuedSend(String text, boolean thinking) {
            this.text = text == null ? "" : text;
            this.thinking = thinking;
        }
    }

    private final List<Slot> slots = new ArrayList<Slot>();
    private int nextSlotId = 1;
    private QueuedSend queuedSend;

    public synchronized Slot beginLoading(String fileName) {
        return beginLoading(fileName, null);
    }

    public synchronized Slot beginLoading(String fileName, String sourceKey) {
        Slot slot = new Slot(nextSlotId++, fileName, sourceKey);
        slots.add(slot);
        return slot;
    }

    public synchronized void markReady(Slot slot) {
        if (slot == null || slot.cancelled) return;
        slot.finished = true;
        slot.failed = false;
    }

    public synchronized void markFailed(Slot slot) {
        if (slot == null) return;
        slot.finished = true;
        slot.failed = true;
        slots.remove(slot);
    }

    public synchronized void cancelSlot(Slot slot) {
        if (slot == null) return;
        slot.cancelled = true;
        slot.finished = true;
        slots.remove(slot);
    }

    public synchronized Slot findSlotBySourceKey(String sourceKey) {
        if (sourceKey == null || sourceKey.length() == 0) return null;
        for (int i = 0; i < slots.size(); i++) {
            Slot s = slots.get(i);
            if (s != null && !s.cancelled && !s.failed && sourceKey.equals(s.sourceKey)) {
                return s;
            }
        }
        return null;
    }

    public synchronized int getSelectionOrder(String sourceKey) {
        if (sourceKey == null || sourceKey.length() == 0) return 0;
        int order = 0;
        for (int i = 0; i < slots.size(); i++) {
            Slot s = slots.get(i);
            if (s != null && !s.cancelled && !s.failed) {
                order++;
                if (sourceKey.equals(s.sourceKey)) {
                    return order;
                }
            }
        }
        return 0;
    }

    public synchronized boolean isSourceLoading(String sourceKey) {
        Slot s = findSlotBySourceKey(sourceKey);
        return s != null && !s.finished;
    }

    public synchronized int getTotalActiveCount() {
        int count = 0;
        for (int i = 0; i < slots.size(); i++) {
            Slot s = slots.get(i);
            if (s != null && !s.cancelled && !s.failed) {
                count++;
            }
        }
        return count;
    }

    public synchronized int getLoadingCount() {
        int count = 0;
        for (int i = 0; i < slots.size(); i++) {
            Slot s = slots.get(i);
            if (s != null && !s.cancelled && !s.finished) {
                count++;
            }
        }
        return count;
    }

    public synchronized List<String> getReadyFiles() {
        List<String> files = new ArrayList<String>();
        for (int i = 0; i < slots.size(); i++) {
            Slot s = slots.get(i);
            if (s != null && !s.cancelled && s.finished && !s.failed && s.fileName != null) {
                files.add(s.fileName);
            }
        }
        return files;
    }

    public synchronized int getReadyCount() {
        int count = 0;
        for (int i = 0; i < slots.size(); i++) {
            Slot s = slots.get(i);
            if (s != null && !s.cancelled && s.finished && !s.failed) {
                count++;
            }
        }
        return count;
    }

    public synchronized boolean hasAnyPendingOrReady() {
        return !slots.isEmpty();
    }

    public synchronized void armQueuedSend(String text, boolean thinking) {
        this.queuedSend = new QueuedSend(text, thinking);
    }

    public synchronized QueuedSend cancelQueuedSend() {
        QueuedSend prev = this.queuedSend;
        this.queuedSend = null;
        return prev;
    }

    public synchronized boolean isSendQueued() {
        return this.queuedSend != null;
    }

    public synchronized QueuedSend pollReadyToDispatch() {
        if (this.queuedSend == null || getLoadingCount() > 0) {
            return null;
        }
        QueuedSend ready = this.queuedSend;
        this.queuedSend = null;
        return ready;
    }

    public synchronized List<String> consumeReadyFiles() {
        List<String> files = getReadyFiles();
        for (int i = slots.size() - 1; i >= 0; i--) {
            Slot s = slots.get(i);
            if (s == null || s.finished || s.cancelled) {
                slots.remove(i);
            }
        }
        return files;
    }

    public synchronized List<String> clearAll() {
        List<String> files = new ArrayList<String>();
        for (int i = 0; i < slots.size(); i++) {
            Slot s = slots.get(i);
            if (s != null) {
                s.cancelled = true;
                if (s.finished && !s.failed && s.fileName != null) {
                    files.add(s.fileName);
                }
            }
        }
        slots.clear();
        queuedSend = null;
        return files;
    }
}
