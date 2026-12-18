package dk.renner.vault.sync;

import dk.renner.vault.config.VaultProperties;
import dk.renner.vault.ingest.IngestFinishedEvent;
import dk.renner.vault.ingest.IngestJobs;
import dk.renner.vault.shared.AppState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Backs your data up to a git repository you own (e.g. a private GitHub repo with a deploy key), automatically
 * after changes, and restores any earlier version. See {@link UserDataSnapshot} for what is synced.
 */
@Service
public class SyncService {
    private static final Logger log = LoggerFactory.getLogger(SyncService.class);
    private static final String URL = "sync.remoteUrl", HASH = "sync.lastSyncedHash", AT = "sync.lastSyncAt",
            ERROR = "sync.lastError", ERROR_AT = "sync.lastErrorAt", CHOICE = "sync.awaitingChoice";
    private static final Pattern GITHUB_HTTPS = Pattern.compile("https?://github\\.com/([^/\\s]+)/([^/\\s]+?)(?:\\.git)?/?");

    private final Path dir;
    private final SyncKeys keys;
    private final UserDataSnapshot snapshot;
    private final AppState state;
    private final IngestJobs ingest;
    private final ApplicationEventPublisher events;
    private volatile boolean running;

    public SyncService(VaultProperties props, UserDataSnapshot snapshot, AppState state, IngestJobs ingest,
                       ApplicationEventPublisher events) {
        this.dir = props.dataDir().resolve("sync");
        this.keys = new SyncKeys(dir);
        this.snapshot = snapshot;
        this.state = state;
        this.ingest = ingest;
        this.events = events;
    }

    public record Status(boolean keyReady, String publicKey, String remoteUrl, boolean awaitingChoice,
                         boolean changesPending, boolean running, String lastSyncAt, String lastError, String lastErrorAt) {}

    public Status status() {
        String pub = keys.load().map(k -> SyncKeys.openSshPublicKey(k.getPublic(), "vault-backup")).orElse(null);
        String url = state.get(URL).orElse(null);
        boolean pending = url != null && !hash(snapshot.export()).equals(state.get(HASH).orElse(""));
        return new Status(pub != null, pub, url, Boolean.parseBoolean(state.get(CHOICE).orElse("false")), pending, running,
                state.get(AT).orElse(null), state.get(ERROR).filter(s -> !s.isEmpty()).orElse(null),
                state.get(ERROR_AT).filter(s -> !s.isEmpty()).orElse(null));
    }

    /** Makes the deploy key if there is none (or a fresh one when {@code replace}). */
    public synchronized Status createKey(boolean replace) throws Exception {
        if (replace || !keys.exists()) keys.generate();
        return status();
    }

    /**
     * Points sync at a repository and checks that the key works. If the repository already holds a backup
     * (e.g. from another PC), nothing is overwritten: you choose between restoring it and replacing it.
     */
    public synchronized Status connect(String url) throws Exception {
        String remote = normalizeUrl(url);
        KeyPair key = keys.load().orElseThrow(() -> new IllegalStateException("Create the key first"));
        Exception failure = null;
        for (String candidate : candidates(remote)) {
            try (GitBackup git = new GitBackup(dir, candidate, key)) {
                git.fetch();
                state.put(URL, candidate);
                state.put(HASH, "");
                clearError();
                boolean hasBackup = git.head() != null;
                state.put(CHOICE, String.valueOf(hasBackup));
                if (hasBackup) return status();
                failure = null;
                break;
            } catch (Exception e) {
                if (failure == null) failure = e;
            }
        }
        if (failure != null) {
            throw new IllegalStateException("Couldn't reach " + remote + ". Check that the public key is added as a "
                    + "deploy key with write access. (" + rootMessage(failure) + ")", failure);
        }
        sync("First backup");
        return status();
    }

    /** GitHub also serves SSH on port 443, for networks that block port 22. */
    static List<String> candidates(String remote) {
        var m = Pattern.compile("git@github\\.com:(.+)").matcher(remote);
        return m.matches() ? List.of(remote, "ssh://git@ssh.github.com:443/" + m.group(1)) : List.of(remote);
    }

    public synchronized void disconnect() {
        for (String k : List.of(URL, HASH, AT, CHOICE)) state.put(k, "");
        clearError();
    }

    /** Commits and pushes the current data if it changed. Returns the new version, or null if nothing changed. */
    public synchronized GitBackup.Version sync(String reason) throws Exception {
        String remote = state.get(URL).filter(s -> !s.isEmpty())
                .orElseThrow(() -> new IllegalStateException("Sync isn't set up"));
        if (Boolean.parseBoolean(state.get(CHOICE).orElse("false")))
            throw new IllegalStateException("The repository already has a backup: restore it or replace it first");
        running = true;
        try (GitBackup git = new GitBackup(dir, remote, keys.load().orElseThrow())) {
            Map<String, String> files = snapshot.export();
            git.fetch();
            GitBackup.Version v = git.commitAndPush(files, reason + ": " + UserDataSnapshot.describe(files));
            state.put(HASH, hash(files));
            state.put(AT, Instant.now().toString());
            clearError();
            if (v != null) log.info("Synced to {}: {}", remote, v.message());
            return v;
        } catch (Exception e) {
            state.put(ERROR, rootMessage(e));
            state.put(ERROR_AT, Instant.now().toString());
            throw e;
        } finally {
            running = false;
        }
    }

    /** Newest first. */
    public synchronized List<GitBackup.Version> history(int limit) throws Exception {
        String remote = state.get(URL).filter(s -> !s.isEmpty()).orElse(null);
        if (remote == null) return List.of();
        try (GitBackup git = new GitBackup(dir, remote, keys.load().orElseThrow())) {
            try {
                git.fetch();
            } catch (Exception e) {
                log.warn("Couldn't fetch backup history, showing the local copy: {}", rootMessage(e));
            }
            return git.history(limit);
        }
    }

    /**
     * Replaces your data with an earlier version. Your current data is synced first, so the restore itself
     * can be undone by restoring the version just before it.
     */
    public synchronized GitBackup.Version restore(String commitId) throws Exception {
        boolean choosing = Boolean.parseBoolean(state.get(CHOICE).orElse("false"));
        if (!choosing) sync("Before restoring an earlier version");
        String remote = state.get(URL).orElseThrow();
        Map<String, String> files;
        GitBackup.Version restored;
        try (GitBackup git = new GitBackup(dir, remote, keys.load().orElseThrow())) {
            files = git.read(commitId);
            restored = git.version(org.eclipse.jgit.lib.ObjectId.fromString(commitId));
        }
        ingest.exclusive(() -> { snapshot.restore(files); return null; });
        events.publishEvent(new IngestFinishedEvent(0)); // rebuild the card links for the restored orders/collection
        state.put(CHOICE, "false");
        return sync("Restored the version from " + java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                .withZone(java.time.ZoneId.systemDefault()).format(restored.time()));
    }

    /** When the repository already had a backup: keep this PC's data and push it as the newest version. */
    public synchronized GitBackup.Version replaceRemote() throws Exception {
        state.put(CHOICE, "false");
        return sync("Replaced with the data on this PC");
    }

    /** Every minute: push if your data changed. After a failure, waits 10 minutes before trying again. */
    @Scheduled(initialDelay = 30_000, fixedDelay = 60_000)
    public void autoSync() {
        if (state.get(URL).filter(s -> !s.isEmpty()).isEmpty() || Boolean.parseBoolean(state.get(CHOICE).orElse("false"))) return;
        var lastError = state.get(ERROR_AT).filter(s -> !s.isEmpty()).map(Instant::parse);
        if (lastError.isPresent() && lastError.get().isAfter(Instant.now().minus(Duration.ofMinutes(10)))) return;
        try {
            if (!hash(snapshot.export()).equals(state.get(HASH).orElse(""))) sync("Auto sync");
        } catch (Exception e) {
            log.warn("Auto sync failed (retrying in 10 minutes): {}", rootMessage(e));
        }
    }

    /** Accepts the URL GitHub shows in the browser as well as the SSH one. */
    static String normalizeUrl(String url) {
        String u = url == null ? "" : url.trim();
        var m = GITHUB_HTTPS.matcher(u);
        if (m.matches()) return "git@github.com:" + m.group(1) + "/" + m.group(2) + ".git";
        if (u.startsWith("git@") || u.startsWith("ssh://")) return u;
        throw new IllegalArgumentException("Use the repository's address, e.g. https://github.com/you/vault-backup");
    }

    static String hash(Map<String, String> files) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (var e : new java.util.TreeMap<>(files).entrySet()) {
                md.update(e.getKey().getBytes(StandardCharsets.UTF_8));
                md.update((byte) 0);
                md.update(e.getValue().getBytes(StandardCharsets.UTF_8));
                md.update((byte) 0);
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void clearError() {
        state.put(ERROR, "");
        state.put(ERROR_AT, "");
    }

    private static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) t = t.getCause();
        return t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
    }
}
