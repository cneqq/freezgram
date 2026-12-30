package app.exteraless.chats;

import org.telegram.tlgen.*;

import android.os.SystemClock;

import org.telegram.messenger.MessageObject;
import org.telegram.tgnet.TLRPC;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;

public final class ScheduledGuard {

    private static final long KEEP_MS = 60_000;

    private static final HashMap<String, HashMap<Integer, Long>> RECENT = new HashMap<>();

    private ScheduledGuard() {
    }

    public static void sent(int account, Object response) {
        if (!(response instanceof TLGen_Updates)) {
            return;
        }
        final long now = SystemClock.elapsedRealtime();
        synchronized (RECENT) {
            for (TLGen_Update update : ((TLGen_Updates) response).updates) {
                if (update instanceof TLGen_Update_updateNewScheduledMessage) {
                    final TLRPC.Message message = ((TLGen_Update_updateNewScheduledMessage) update).message;
                    if (message == null || message.id <= 0) {
                        continue;
                    }
                    final String key = account + "_" + MessageObject.getDialogId(message);
                    HashMap<Integer, Long> ids = RECENT.get(key);
                    if (ids == null) {
                        RECENT.put(key, ids = new HashMap<>());
                    }
                    ids.put(message.id, now);
                }
            }
        }
    }

    public static boolean stale(int account, long dialogId, TLGen_messages_Messages res) {
        final long now = SystemClock.elapsedRealtime();
        final HashSet<Integer> missing = new HashSet<>();
        synchronized (RECENT) {
            final String key = account + "_" + dialogId;
            final HashMap<Integer, Long> ids = RECENT.get(key);
            if (ids == null) {
                return false;
            }
            for (Iterator<Map.Entry<Integer, Long>> it = ids.entrySet().iterator(); it.hasNext(); ) {
                final Map.Entry<Integer, Long> entry = it.next();
                if (now - entry.getValue() > KEEP_MS) {
                    it.remove();
                } else {
                    missing.add(entry.getKey());
                }
            }
            if (ids.isEmpty()) {
                RECENT.remove(key);
            }
        }
        if (missing.isEmpty() || res == null || res.messages == null) {
            return false;
        }
        for (TLRPC.Message message : res.messages) {
            if (message != null) {
                missing.remove(message.id);
            }
        }
        return !missing.isEmpty();
    }
}
