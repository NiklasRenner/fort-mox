package dk.renner.vault.ingest;

import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Runs ingests in the background, one file at a time (SQLite has a single writer anyway),
 * and keeps progress in memory so the UI can poll it.
 */
@Component
public class IngestJobs {
    private final IngestService ingest;
    private final dk.renner.vault.shared.Activity activity;
    private final org.springframework.context.ApplicationEventPublisher events;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ingest");
        t.setDaemon(true);
        return t;
    });
    private final Map<String, Job> jobs = new ConcurrentHashMap<>();

    public IngestJobs(IngestService ingest, org.springframework.context.ApplicationEventPublisher events,
                      dk.renner.vault.shared.Activity activity) {
        this.ingest = ingest;
        this.activity = activity;
        this.events = events;
    }

    /**
     * A file to ingest. {@code deleteAfter} is true for temporary upload copies.
     * {@code moveToAfter}, if set, is a folder the file is moved into once handled (used for the inbox).
     */
    public record Item(Path path, String displayName, boolean deleteAfter, Path moveToAfter) {
        public Item(Path path, String displayName, boolean deleteAfter) {
            this(path, displayName, deleteAfter, null);
        }
    }

    public static final class Job {
        public final String id = UUID.randomUUID().toString();
        public final String startedAt = Instant.now().toString();
        /** Grows when the browser uploads a big selection in several requests (see {@link #append}). */
        public final java.util.concurrent.atomic.AtomicInteger total = new java.util.concurrent.atomic.AtomicInteger();
        public final List<ImportResult> results = Collections.synchronizedList(new ArrayList<>());
        public volatile String current;
        public volatile boolean done;
    }

    public Job submit(List<Item> items) {
        Job job = new Job();
        jobs.put(job.id, job);
        enqueue(job, items);
        return job;
    }

    /** Adds more files to an existing job; returns null if the job is unknown. */
    public Job append(String jobId, List<Item> items) {
        Job job = jobs.get(jobId);
        if (job == null) return null;
        enqueue(job, items);
        return job;
    }

    private void enqueue(Job job, List<Item> items) {
        job.total.addAndGet(items.size());
        job.done = false;
        worker.submit(() -> {
            for (Item item : items) {
                job.current = item.displayName();
                job.results.add(handle(item));
            }
            try {
                events.publishEvent(new IngestFinishedEvent(items.size()));
            } finally {
                job.current = null;
                job.done = job.results.size() >= job.total.get();
            }
            return null;
        });
    }

    private ImportResult handle(Item item) {
        ImportResult result = importOne(item);
        try {
            if (item.deleteAfter()) {
                Files.deleteIfExists(item.path());
            } else if (item.moveToAfter() != null && result.status() != ImportResult.Status.FAILED) {
                Files.createDirectories(item.moveToAfter());
                Files.move(item.path(), item.moveToAfter().resolve(item.path().getFileName()),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (java.io.IOException e) {
            // the import itself succeeded; a leftover temp/inbox file is harmless
        }
        return result;
    }

    /** Ingests one file on the ingest thread and waits for the result (used by scheduled downloads). */
    public ImportResult runNow(Item item) {
        return exclusive(() -> {
            ImportResult r = importOne(item);
            events.publishEvent(new IngestFinishedEvent(1));
            return r;
        });
    }

    /**
     * Runs any database-heavy write on the ingest thread and waits for it, so big writes
     * (e.g. the Scryfall import) never compete with file imports for SQLite's single write lock.
     */
    public <T> T exclusive(java.util.concurrent.Callable<T> work) {
        try {
            return worker.submit(work).get();
        } catch (java.util.concurrent.ExecutionException e) {
            if (e.getCause() instanceof RuntimeException re) throw re;
            throw new IllegalStateException(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private ImportResult importOne(Item item) {
        try (var busy = activity.start("Importing " + item.displayName())) {
            return ingest.ingest(item.path(), item.displayName());
        }
    }

    public Job get(String id) {
        return jobs.get(id);
    }
}
