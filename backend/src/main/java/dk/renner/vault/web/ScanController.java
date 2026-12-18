package dk.renner.vault.web;

import dk.renner.vault.scans.LiveScanService;
import dk.renner.vault.scans.ScanRepository;
import dk.renner.vault.scans.recognition.IndexBuilder;
import dk.renner.vault.scans.ScanService;
import dk.renner.vault.scans.ScanTags;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.util.List;

/** The Scan page: photos of cards, stored as a labelled dataset (see ScanService). */
@RestController
@RequestMapping("/api/scans")
public class ScanController {
    private final ScanService scans;
    private final ScanRepository repo;
    private final LiveScanService live;
    private final IndexBuilder index;

    public ScanController(ScanService scans, ScanRepository repo, LiveScanService live, IndexBuilder index) {
        this.scans = scans;
        this.repo = repo;
        this.live = live;
        this.index = index;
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
                             @RequestParam(required = false) String notes) throws IOException {
        try (var in = file.getInputStream()) {
            var saved = scans.save(in, file.getContentType(), file.getOriginalFilename(),
                    ScanTags.clean(idProduct, printingId, finish, sleeve, lighting, notes));
            return new SaveResult(saved.photo(), saved.duplicate());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    public record TagsBody(Integer idProduct, String printingId, String finish, String sleeve, String lighting, String notes,
                           Boolean confirmed) {}

    /** Replaces all of a photo's tags (send the ones to keep too). {@code confirmed} is only changed when sent. */
    @PutMapping("/{id}")
    public ScanRepository.Photo update(@PathVariable long id, @RequestBody TagsBody b) throws IOException {
        try {
            return scans.update(id, ScanTags.clean(b.idProduct(), b.printingId(), b.finish(), b.sleeve(), b.lighting(), b.notes()),
                            b.confirmed())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /**
     * Live scanner: says which card the frame shows and saves it (not when there's no card in it, unless
     * {@code force}). {@code guide}: "x,y,w,h" fractions of the frame. photo is null for NO_CARD.
     */
    @PostMapping(value = "/live", consumes = "multipart/form-data")
    public LiveScanService.Captured live(@RequestParam("file") MultipartFile file,
                                         @RequestParam(required = false) String guide,
                                         @RequestParam(required = false) String sleeve,
                                         @RequestParam(defaultValue = "false") boolean force) throws IOException, InterruptedException {
        try {
            return live.capture(file.getBytes(), file.getContentType(), guide, sleeve, force);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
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
