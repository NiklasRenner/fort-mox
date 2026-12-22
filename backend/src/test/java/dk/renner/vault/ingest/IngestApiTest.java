package dk.renner.vault.ingest;

import dk.renner.vault.AppTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import tools.jackson.databind.JsonNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Getting files in: uploads (in several requests), importing a folder, and the inbox. */
class IngestApiTest extends AppTest {
    @Autowired InboxWatcher inbox;

    static MockMultipartFile file(String fixture, String name) throws Exception {
        return new MockMultipartFile("files", name, "application/octet-stream", Files.readAllBytes(fixture(fixture)));
    }

    /** The job once every file is handled. */
    JsonNode finished(String jobId) throws Exception {
        Instant giveUp = Instant.now().plus(Duration.ofSeconds(30));
        while (Instant.now().isBefore(giveUp)) {
            JsonNode job = read(get("/api/ingest/jobs/" + jobId));
            if (job.get("done").asBoolean()) return job;
            Thread.sleep(50);
        }
        throw new AssertionError("Import job never finished");
    }

    static List<String> statuses(JsonNode job) {
        return job.get("results").valueStream().map(r -> r.get("fileName").asString() + " " + r.get("status").asString()).toList();
    }

    @Test
    void uploadsAreImportedInOneJobEvenWhenSentInParts() throws Exception {
        String job = read(multipart("/api/ingest/upload")
                .file(file("orders-a.csv", "a.csv")).file(new MockMultipartFile("files", "notes.txt", "text/plain", "hi".getBytes())))
                .get("id").asString();
        JsonNode same = read(multipart("/api/ingest/upload").file(file("orders-a.csv", "again.csv")).param("jobId", job));
        assertThat(same.get("id").asString()).isEqualTo(job);
        assertThat(same.get("total").asInt()).isEqualTo(3);

        JsonNode done = finished(job);
        assertThat(statuses(done)).containsExactly("a.csv IMPORTED", "notes.txt SKIPPED", "again.csv DUPLICATE");
        assertThat(done.get("processed").asInt()).isEqualTo(3);
        assertThat(done.get("current").isNull()).isTrue();
        // the uploads' temporary copies are gone
        try (var left = Files.list(dataDir.resolve("tmp"))) {
            assertThat(left).isEmpty();
        }

        mvc.perform(get("/api/ingest/files")).andExpect(jsonPath("$[*].fileName", hasItem("a.csv")))
                .andExpect(jsonPath("$[*].fileName", not(hasItem("notes.txt"))));
        mvc.perform(multipart("/api/ingest/upload").file(file("orders-a.csv", "a.csv")).param("jobId", "nope"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/ingest/jobs/nope")).andExpect(status().isNotFound());
    }

    @Test
    void importsAFolderAndLeavesItsFilesWhereTheyAre() throws Exception {
        Path folder = Files.createDirectories(dataDir.resolve("my files/2026"));
        Files.copy(fixture("guide-2026-07-01.json"), folder.resolve("guide.json"));

        JsonNode job = finished(read(withJson(post("/api/ingest/scan"), json(Map.of("path", folder.getParent().toString()))))
                .get("id").asString());
        assertThat(statuses(job)).containsExactly(Path.of("2026", "guide.json") + " IMPORTED");
        assertThat(folder.resolve("guide.json")).exists();
        mvc.perform(get("/api/prices/dates")).andExpect(jsonPath("$", hasSize(1)));

        mvc.perform(withJson(post("/api/ingest/scan"), json(Map.of("path", folder.resolve("gone").toString()))))
                .andExpect(status().isBadRequest()).andExpect(status().reason(startsWith("Not a folder: ")));
        mvc.perform(get("/api/ingest/config")).andExpect(jsonPath("$.inboxDir").value(dataDir.resolve("inbox").toAbsolutePath().toString()));
    }

    @Test
    void inboxFilesAreImportedAndMovedAside() throws Exception {
        inbox.scan(); // no inbox folder yet: nothing to do
        Path dir = Files.createDirectories(dataDir.resolve("inbox"));
        Files.copy(fixture("orders-b-overlapping.csv"), dir.resolve("b.csv"));
        Files.writeString(dir.resolve("download.json.part"), "half a file");

        inbox.scan();
        Path moved = dir.resolve("processed/b.csv");
        for (int i = 0; i < 600 && !Files.exists(moved); i++) Thread.sleep(50);
        assertThat(moved).exists();
        assertThat(dir.resolve("b.csv")).doesNotExist();
        assertThat(dir.resolve("download.json.part")).exists(); // still being written
        mvc.perform(get("/api/orders")).andExpect(jsonPath("$", not(empty())));
    }
}
