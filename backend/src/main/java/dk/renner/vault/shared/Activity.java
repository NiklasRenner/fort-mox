package dk.renner.vault.shared;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * What the backend is busy with right now (imports, rebuilds), shown by /api/status so the UI can say
 * "Updating data…" instead of looking broken. Use as {@code try (var t = activity.start("…")) { … }}.
 */
@Component
public class Activity {
    private final Map<Long, String> running = new ConcurrentSkipListMap<>();
    private final AtomicLong ids = new AtomicLong();

    public interface Task extends AutoCloseable {
        @Override
        void close();
    }

    public Task start(String what) {
        long id = ids.incrementAndGet();
        running.put(id, what);
        return () -> running.remove(id);
    }

    /** Oldest first. */
    public List<String> running() {
        return List.copyOf(running.values());
    }
}
