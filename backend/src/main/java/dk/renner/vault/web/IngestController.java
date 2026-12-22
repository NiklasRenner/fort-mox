package dk.renner.vault.web;

import dk.renner.vault.config.VaultProperties;
import dk.renner.vault.ingest.ImportResult;
import dk.renner.vault.ingest.IngestJobs;
import dk.renner.vault.ingest.SourceFileRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

@RestController
@RequestMapping("/api/ingest")
public class IngestController {
    private final IngestJobs jobs;
    private final VaultProperties props;
    private final SourceFileRepository sourceFiles;

    public IngestController(IngestJobs jobs, VaultProperties props, SourceFileRepository sourceFiles) {
        this.jobs = jobs;
        this.props = props;
        this.sourceFiles = sourceFiles;
    }

    public record JobView(String id, String startedAt, int total, int processed, String current, boolean done,
                          List<ImportResult> results) {
        static JobView of(IngestJobs.Job j) {
            List<ImportResult> copy;
            synchronized (j.results) {
                copy = List.copyOf(j.results);
            }
            return new JobView(j.id, j.startedAt, j.total.get(), copy.size(), j.current, j.done, copy);
        }
    }

    /**
     * Upload files of any supported kind. The frontend sends big selections in several requests;
     * pass the first response's job id as {@code jobId} to add to the same job.
     */
    @PostMapping(value = "/upload", consumes = "multipart/form-data")
    public JobView upload(@RequestParam("files") List<MultipartFile> files,
                          @RequestParam(required = false) String jobId) throws IOException {
        Path tmpDir = props.dataDir().resolve("tmp");
        Files.createDirectories(tmpDir);
        List<IngestJobs.Item> items = new ArrayList<>();
        for (MultipartFile f : files) {
            Path tmp = Files.createTempFile(tmpDir, "upload-", ".bin");
            f.transferTo(tmp);
            String name = f.getOriginalFilename() == null ? tmp.getFileName().toString() : f.getOriginalFilename();
            items.add(new IngestJobs.Item(tmp, name, true));
        }
        if (jobId != null && !jobId.isBlank()) {
            var job = jobs.append(jobId, items);
            if (job == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown import job " + jobId);
            return JobView.of(job);
        }
        return JobView.of(jobs.submit(items));
    }

    /** Import everything in a folder (recursively). Defaults to the configured inbox. */
    @PostMapping("/scan")
    public JobView scan(@RequestBody(required = false) ScanRequest request) throws IOException {
        Path dir = request != null && request.path() != null && !request.path().isBlank()
                ? Path.of(request.path()) : props.inboxDir();
        if (!Files.isDirectory(dir)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Not a folder: " + dir.toAbsolutePath());
        }
        List<IngestJobs.Item> items;
        try (Stream<Path> walk = Files.walk(dir)) {
            items = walk.filter(Files::isRegularFile)
                    .sorted() // oldest price guides first when named by date
                    .map(p -> new IngestJobs.Item(p, dir.relativize(p).toString(), false))
                    .toList();
        }
        return JobView.of(jobs.submit(items));
    }

    public record ScanRequest(String path) {}

    @GetMapping("/jobs/{id}")
    public JobView job(@PathVariable String id) {
        var job = jobs.get(id);
        if (job == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return JobView.of(job);
    }

    @GetMapping("/files")
    public List<SourceFileRepository.SourceFile> files(@RequestParam(defaultValue = "100") int limit) {
        return sourceFiles.recent(limit);
    }

    @GetMapping("/config")
    public Object config() {
        return Map.of("inboxDir", props.inboxDir().toAbsolutePath().toString());
    }
}
