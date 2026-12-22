package dk.renner.vault.scans;

import dk.renner.vault.config.VaultProperties;
import dk.renner.vault.shared.Hashing;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Stores Scan page photos as a dataset in {@code <data-dir>/scans}: one folder per day, files numbered in the order
 * they were taken, and {@code labels.jsonl} next to them with one line per photo (file, card, set, collector number,
 * finish, sleeve, lighting, notes). That file is rewritten after every change, so scripts can read the folder
 * without the backend running. The database row is the source of truth.
 */
@Service
public class ScanService {
    public static final String MANIFEST = "labels.jsonl";

    private final ScanRepository repo;
    private final Path dir;
    private final JsonMapper json = JsonMapper.builder().build();

    public ScanService(ScanRepository repo, VaultProperties props) {
        this.repo = repo;
        this.dir = props.dataDir().resolve("scans");
    }

    public Path dir() {
        return dir;
    }

    public record Saved(ScanRepository.Photo photo, boolean duplicate) {}

    public synchronized Saved save(InputStream in, String contentType, String originalName, ScanRepository.Tags tags)
            throws IOException {
        if (contentType == null || !contentType.toLowerCase().startsWith("image/"))
            throw new IllegalArgumentException("Not an image: " + contentType);
        Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir, "upload-", ".part");
        try {
            String sha;
            try (var digesting = new DigestInputStream(in, Hashing.sha256())) {
                Files.copy(digesting, tmp, StandardCopyOption.REPLACE_EXISTING);
                sha = Hashing.hex(digesting.getMessageDigest());
            }
            var existing = repo.findBySha(sha);
            if (existing.isPresent()) return new Saved(existing.get(), true);

            long bytes = Files.size(tmp);
            if (bytes == 0) throw new IllegalArgumentException("Empty file");
            String day = LocalDate.now(ZoneId.systemDefault()).toString();
            String file = day + "/" + String.format("%05d", repo.nextId()) + "-" + sha.substring(0, 8) + "."
                    + ScanTags.extension(contentType, originalName);
            Path target = dir.resolve(file);
            Files.createDirectories(target.getParent());
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE);
            long id = repo.insert(file, sha, contentType, bytes, originalName, Instant.now().toString(), tags);
            writeManifest();
            return new Saved(repo.find(id).orElseThrow(), false);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    public synchronized Optional<ScanRepository.Photo> update(long id, ScanRepository.Tags tags) throws IOException {
        return update(id, tags, null, false);
    }

    /**
     * Replaces the tags; {@code confirmed} null leaves that flag as it is. A version still to be picked is settled by
     * another printing, or by {@code versionPicked} (the suggested one was right).
     */
    public synchronized Optional<ScanRepository.Photo> update(long id, ScanRepository.Tags tags, Boolean confirmed,
                                                              boolean versionPicked) throws IOException {
        var before = repo.find(id).orElse(null);
        if (before == null) return Optional.empty();
        repo.update(id, tags);
        if (versionPicked || !Objects.equals(before.printingId(), tags.printingId())) repo.setVersionOptions(id, List.of());
        if (confirmed != null) repo.setConfirmed(id, confirmed);
        writeManifest();
        return repo.find(id);
    }

    /** Stores the live scanner's guess for a saved frame. */
    public synchronized ScanRepository.Photo recordGuess(long id, String guide, String printingId, Integer inliers,
                                                         Integer millis) throws IOException {
        repo.setGuess(id, guide, printingId, inliers, millis);
        writeManifest();
        return repo.find(id).orElseThrow();
    }

    /** The scanner couldn't tell which version it is: the printings it could be, the suggested one first. */
    public synchronized void askVersion(long id, List<String> printingIds) {
        repo.setVersionOptions(id, printingIds);
    }

    public synchronized boolean delete(long id) throws IOException {
        var photo = repo.find(id);
        if (photo.isEmpty()) return false;
        repo.delete(id);
        Files.deleteIfExists(file(photo.get()));
        writeManifest();
        return true;
    }

    public Optional<ScanRepository.Photo> find(long id) {
        return repo.find(id);
    }

    public Path file(ScanRepository.Photo p) {
        Path f = dir.resolve(p.file()).normalize();
        if (!f.startsWith(dir.normalize())) throw new IllegalStateException("Bad path " + p.file());
        return f;
    }

    /** One JSON object per photo, oldest first. Same content as GET /api/scans/labels.jsonl. */
    public String manifest() {
        var out = new StringBuilder();
        for (var p : repo.all()) out.append(json.writeValueAsString(manifestLine(p))).append('\n');
        return out.toString();
    }

    private static Map<String, Object> manifestLine(ScanRepository.Photo p) {
        var m = new LinkedHashMap<String, Object>();
        m.put("file", p.file());
        m.put("takenAt", p.takenAt());
        m.put("sha256", p.sha256());
        m.put("printingId", p.printingId());
        m.put("idProduct", p.idProduct());
        m.put("name", p.name());
        m.put("setCode", p.setCode());
        m.put("collectorNumber", p.collectorNumber());
        m.put("finish", p.finish());
        m.put("sleeve", p.sleeve());
        m.put("lighting", p.lighting());
        m.put("notes", p.notes());
        m.put("source", p.source());
        m.put("confirmed", p.confirmed());
        if (p.guide() != null) m.put("guide", p.guide());
        if ("live".equals(p.source())) {
            m.put("guessPrintingId", p.guessPrintingId());
            m.put("guessInliers", p.guessInliers());
            m.put("guessMs", p.guessMs());
        }
        return m;
    }

    private void writeManifest() throws IOException {
        Files.createDirectories(dir);
        Path tmp = dir.resolve(MANIFEST + ".tmp");
        Files.writeString(tmp, manifest());
        Files.move(tmp, dir.resolve(MANIFEST), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
