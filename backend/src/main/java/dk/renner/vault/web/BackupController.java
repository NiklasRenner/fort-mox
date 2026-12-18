package dk.renner.vault.web;

import dk.renner.vault.sync.GitBackup;
import dk.renner.vault.sync.SyncService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Backup & sync of your data to a git repository (see the sync package). Errors come back as {"message": ...}. */
@RestController
@RequestMapping("/api/backup")
public class BackupController {
    private final SyncService sync;

    public BackupController(SyncService sync) {
        this.sync = sync;
    }

    @GetMapping("/status")
    public SyncService.Status status() {
        return sync.status();
    }

    @PostMapping("/key")
    public SyncService.Status createKey(@RequestParam(defaultValue = "false") boolean replace) throws Exception {
        return sync.createKey(replace);
    }

    public record ConnectRequest(String url) {}

    @PostMapping("/connect")
    public SyncService.Status connect(@RequestBody ConnectRequest req) throws Exception {
        return sync.connect(req.url());
    }

    @PostMapping("/disconnect")
    public SyncService.Status disconnect() {
        sync.disconnect();
        return sync.status();
    }

    @PostMapping("/sync")
    public Map<String, Object> syncNow() throws Exception {
        GitBackup.Version v = sync.sync("Synced by hand");
        return v == null ? Map.of("changed", false) : Map.of("changed", true, "version", v);
    }

    @GetMapping("/history")
    public List<GitBackup.Version> history(@RequestParam(defaultValue = "100") int limit) throws Exception {
        return sync.history(Math.min(limit, 500));
    }

    @PostMapping("/restore/{commit}")
    public Map<String, Object> restore(@PathVariable String commit) throws Exception {
        if (!commit.matches("[0-9a-f]{40}")) throw new IllegalArgumentException("Not a version id");
        GitBackup.Version v = sync.restore(commit);
        return v == null ? Map.of("changed", false) : Map.of("changed", true, "version", v);
    }

    /** The repository already had a backup and you want this PC's data to win. */
    @PostMapping("/replace")
    public Map<String, Object> replace() throws Exception {
        GitBackup.Version v = sync.replaceRemote();
        return v == null ? Map.of("changed", false) : Map.of("changed", true, "version", v);
    }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<Map<String, String>> badRequest(RuntimeException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("message", e.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> failed(Exception e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) t = t.getCause();
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("message", "Sync failed: " + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage())));
    }
}
