package dk.renner.vault.web;

import dk.renner.vault.scans.LiveScanService;
import dk.renner.vault.scans.ScanImport;
import dk.renner.vault.scans.ScanRepository;
import dk.renner.vault.scans.ScanService;
import dk.renner.vault.scans.ScanSessions;
import dk.renner.vault.scans.ScanTags;
import dk.renner.vault.scans.recognition.CardRecognizer;
import dk.renner.vault.scans.recognition.IndexBuilder;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.Callable;

/** The Scan page: photos of cards, stored as a labelled dataset (see ScanService). */
@RestController
@RequestMapping("/api/scans")
public class ScanController {
    private final ScanService scans;
    private final ScanRepository repo;
    private final LiveScanService live;
    private final IndexBuilder index;
    private final ScanImport toAdd;
    private final CardRecognizer recognizer;
    private final ScanSessions sessions;

    public ScanController(ScanService scans, ScanRepository repo, LiveScanService live, IndexBuilder index,
                          ScanImport toAdd, CardRecognizer recognizer, ScanSessions sessions) {
        this.scans = scans;
        this.repo = repo;
        this.live = live;
        this.index = index;
        this.toAdd = toAdd;
        this.recognizer = recognizer;
        this.sessions = sessions;
    }

    /** Input the services refuse (IllegalArgumentException) answers 400 with their message. */
    private static <T> T checked(Callable<T> action) throws Exception {
        try {
            return action.call();
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    public record Overview(int total, int labelled, String folder, List<ScanRepository.Photo> recent) {}

    @GetMapping
    public Overview list(@RequestParam(defaultValue = "30") int limit, @RequestParam(defaultValue = "0") int offset) {
        var c = repo.counts();
        return new Overview(c.total(), c.labelled(), scans.dir().toAbsolutePath().toString(),
                repo.recent(Math.clamp(limit, 1, 200), Math.max(offset, 0)));
    }

    public record SaveResult(ScanRepository.Photo photo, boolean duplicate) {}

    @PostMapping(consumes = "multipart/form-data")
    public SaveResult upload(@RequestParam("file") MultipartFile file,
                             @RequestParam(required = false) Integer idProduct,
                             @RequestParam(required = false) String printingId,
                             @RequestParam(required = false) String finish,
                             @RequestParam(required = false) String sleeve,
                             @RequestParam(required = false) String lighting,
                             @RequestParam(required = false) String notes) throws Exception {
        return checked(() -> {
            try (var in = file.getInputStream()) {
                var saved = scans.save(in, file.getContentType(), file.getOriginalFilename(),
                        ScanTags.clean(idProduct, printingId, finish, sleeve, lighting, notes));
                return new SaveResult(saved.photo(), saved.duplicate());
            }
        });
    }

    public record TagsBody(Integer idProduct, String printingId, String finish, String sleeve, String lighting, String notes,
                           Boolean confirmed, Boolean versionPicked) {}

    /** Replaces all of a photo's tags (send the ones to keep too). {@code confirmed} is only changed when sent;
     *  {@code versionPicked}: this printing answers "which version?". */
    @PutMapping("/{id}")
    public ScanRepository.Photo update(@PathVariable long id, @RequestBody TagsBody b) throws Exception {
        var tags = checked(() -> ScanTags.clean(b.idProduct(), b.printingId(), b.finish(), b.sleeve(), b.lighting(), b.notes()));
        return checked(() -> scans.update(id, tags, b.confirmed(), Boolean.TRUE.equals(b.versionPicked())))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /**
     * Live scanner: says which card the frame shows and saves it (not when there's no card in it, unless
     * {@code force}). {@code guide}: "x,y,w,h" fractions of the frame. photo is null for NO_CARD.
     */
    @PostMapping(value = "/live", consumes = "multipart/form-data")
    public LiveScanService.Captured live(@RequestParam("file") MultipartFile file,
                                         @RequestParam(required = false) String guide,
                                         @RequestParam(required = false) String sleeve,
                                         @RequestParam(defaultValue = "false") boolean force) throws Exception {
        return checked(() -> live.capture(file.getBytes(), file.getContentType(), guide, sleeve, force));
    }

    /**
     * Live scanner, first step: is there a card in this (small) frame? Takes ~50 ms, so the phone only uploads the
     * full frame, and beeps "got it", when there is.
     */
    @PostMapping(value = "/live/probe", consumes = "multipart/form-data")
    public CardRecognizer.Probe probe(@RequestParam("file") MultipartFile file) throws Exception {
        return checked(() -> recognizer.probe(file.getBytes()));
    }

    /**
     * The phone's own diary of the live scanner (each shot, check, read and error, with times), so problems that
     * only show on the phone can be seen afterwards: appended to data/scans/phone-log.txt.
     */
    @PostMapping(value = "/live/log", consumes = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<Void> phoneLog(@RequestBody String lines) throws IOException {
        if (lines.length() > 200_000) throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE);
        Files.createDirectories(scans.dir());
        var clean = lines.replace("\r", "").strip();
        if (!clean.isEmpty()) {
            synchronized (this) {
                Files.writeString(scans.dir().resolve("phone-log.txt"), "# received " + Instant.now() + "\n" + clean + "\n",
                        StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
        }
        return ResponseEntity.noContent().build();
    }

    // ----- scan sessions (one sitting at the live scanner, e.g. one deck) -----

    @GetMapping("/sessions")
    public List<ScanSessions.Session> sessions() {
        return sessions.list();
    }

    /** The open session, or 204 when there is none (the next card scanned starts one). */
    @GetMapping("/sessions/current")
    public ResponseEntity<ScanSessions.Session> currentSession() {
        return sessions.current().map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    public record SessionBody(String name, Boolean ended) {}

    /** Ends the open session, if any, and starts a new one (a blank name gets a date name). */
    @PostMapping("/sessions")
    public ScanSessions.Session startSession(@RequestBody(required = false) SessionBody b) {
        return sessions.start(b == null ? null : b.name());
    }

    public record Deleted(int dropped) {}

    /**
     * Deletes a session; its cards still waiting to be added leave the list (photos are kept). {@code earlier} instead
     * of an id: the waiting scans from before sessions.
     */
    @DeleteMapping("/sessions/{id}")
    public Deleted deleteSession(@PathVariable String id) {
        if ("earlier".equals(id)) return new Deleted(sessions.delete(null));
        try {
            long n = Long.parseLong(id);
            if (sessions.find(n).isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            return new Deleted(sessions.delete(n));
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Not a session: " + id);
        }
    }

    /** Rename it ({@code name}) and/or end it ({@code ended: true}). */
    @PatchMapping("/sessions/{id}")
    public ScanSessions.Session updateSession(@PathVariable long id, @RequestBody SessionBody b) throws Exception {
        checked(() -> {
            if (b.name() != null) sessions.rename(id, b.name());
            if (Boolean.TRUE.equals(b.ended())) sessions.end(id);
            return null;
        });
        return sessions.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    // ----- scanned cards waiting to be added to the collection -----

    @GetMapping("/to-add")
    public List<ScanImport.Entry> toAdd() {
        return toAdd.list();
    }

    /**
     * Adds {@code add} to the collection (one copy each) and takes {@code skip} and {@code remove} off the list. With
     * {@code deck}, add and skip also go into that deck (deckId) or a new one (newName); {@code commanders} on the commander board.
     */
    public record AcceptBody(List<Long> add, List<Long> skip, List<Long> remove, ScanImport.DeckTarget deck) {}

    @PostMapping("/to-add/accept")
    public ScanImport.Outcome accept(@RequestBody AcceptBody b) {
        try {
            return toAdd.accept(orNone(b.add()), orNone(b.skip()), orNone(b.remove()), b.deck());
        } catch (IllegalArgumentException | NoSuchElementException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    private static List<Long> orNone(List<Long> ids) {
        return ids == null ? List.of() : ids;
    }

    /** Off the list without adding it (the photo is kept as test data). */
    @PostMapping("/to-add/{id}/skip")
    public ResponseEntity<Void> skip(@PathVariable long id) {
        toAdd.skip(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/index")
    public IndexBuilder.Status indexStatus() {
        return index.status();
    }

    @PostMapping("/index/start")
    public IndexBuilder.Status startIndex() {
        index.start();
        return index.status();
    }

    @PostMapping("/index/pause")
    public IndexBuilder.Status pauseIndex() {
        index.pause();
        return index.status();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable long id) throws IOException {
        return scans.delete(id) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @GetMapping("/{id}/image")
    public ResponseEntity<FileSystemResource> image(@PathVariable long id) {
        var photo = repo.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var f = scans.file(photo);
        if (!Files.exists(f)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePrivate().immutable())
                .contentType(MediaType.parseMediaType(photo.contentType()))
                .body(new FileSystemResource(f));
    }

    /** The dataset's labels, one JSON object per line (same as labels.jsonl in the scans folder). */
    @GetMapping(value = "/labels.jsonl", produces = "application/x-ndjson")
    public String labels() {
        return scans.manifest();
    }
}
