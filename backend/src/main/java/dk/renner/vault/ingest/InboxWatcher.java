package dk.renner.vault.ingest;

import dk.renner.vault.config.VaultProperties;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * Picks up anything dropped into the inbox folder (data/inbox by default), on startup and every 10 minutes.
 * Handled files move to inbox/processed so they're never hashed again. Point an external download script here.
 */
@Component
public class InboxWatcher {
    static final String PROCESSED = "processed";
    private final VaultProperties props;
    private final IngestJobs jobs;

    public InboxWatcher(VaultProperties props, IngestJobs jobs) {
        this.props = props;
        this.jobs = jobs;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(fixedDelay = 10 * 60 * 1000, initialDelay = 10 * 60 * 1000)
    public void scan() throws IOException {
        Path inbox = props.inboxDir();
        if (inbox == null || !Files.isDirectory(inbox)) return;
        Path processed = inbox.resolve(PROCESSED);
        List<IngestJobs.Item> items;
        try (Stream<Path> walk = Files.walk(inbox)) {
            items = walk.filter(Files::isRegularFile)
                    .filter(p -> !p.startsWith(processed))
                    .filter(p -> !p.getFileName().toString().endsWith(".part"))
                    .sorted()
                    .map(p -> new IngestJobs.Item(p, "inbox/" + inbox.relativize(p), false, processed))
                    .toList();
        }
        if (!items.isEmpty()) jobs.submit(items);
    }
}
