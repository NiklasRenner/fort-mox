package dk.renner.vault.scans;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** The Scan page's API on a throwaway data folder: store, dedupe, label, list, serve, delete, and labels.jsonl. */
@SpringBootTest
@AutoConfigureMockMvc
class ScanApiTest {

    @TempDir
    static Path dataDir;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("vault.data-dir", () -> dataDir.toString());
        r.add("vault.inbox-dir", () -> dataDir.resolve("inbox").toString());
        r.add("vault.auto-download", () -> "false");
    }

    @Autowired MockMvc mvc;
    final JsonMapper json = JsonMapper.builder().build();

    static MockMultipartFile photo(String bytes, String type) {
        return new MockMultipartFile("file", "IMG_0001.JPG", type, bytes.getBytes());
    }

    @Test
    void photosRoundTrip() throws Exception {
        var body = mvc.perform(multipart("/api/scans").file(photo("fake jpeg 1", "image/jpeg"))
                        .param("printingId", "abc-123").param("idProduct", "42").param("finish", "Foil")
                        .param("sleeve", "double").param("lighting", "lamp").param("notes", "  glare  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicate").value(false))
                .andExpect(jsonPath("$.photo.finish").value("foil"))
                .andExpect(jsonPath("$.photo.notes").value("glare"))
                .andExpect(jsonPath("$.photo.file", matchesPattern("\\d{4}-\\d{2}-\\d{2}/\\d{5}-[0-9a-f]{8}\\.jpg")))
                .andReturn().getResponse().getContentAsString();
        long id = json.readTree(body).get("photo").get("id").asLong();
        String file = json.readTree(body).get("photo").get("file").asString();
        Path stored = dataDir.resolve("scans").resolve(file);
        assertThat(stored).hasContent("fake jpeg 1");

        // Same bytes again: stored once
        mvc.perform(multipart("/api/scans").file(photo("fake jpeg 1", "image/jpeg")))
                .andExpect(jsonPath("$.duplicate").value(true))
                .andExpect(jsonPath("$.photo.id").value(id));
        mvc.perform(multipart("/api/scans").file(photo("fake jpeg 2", "image/jpeg")).param("sleeve", "none"))
                .andExpect(jsonPath("$.photo.printingId").value(nullValue()));

        mvc.perform(get("/api/scans"))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.labelled").value(1))
                .andExpect(jsonPath("$.recent[1].id").value(id));

        mvc.perform(get("/api/scans/" + id + "/image"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/jpeg"))
                .andExpect(content().string("fake jpeg 1"));

        // Relabel: the update replaces every tag
        mvc.perform(put("/api/scans/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"printingId\":\"def-456\",\"finish\":\"nonfoil\",\"sleeve\":\"single\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.printingId").value("def-456"))
                .andExpect(jsonPath("$.lighting").value(nullValue()));

        String labels = Files.readString(dataDir.resolve("scans").resolve(ScanService.MANIFEST));
        assertThat(labels.lines()).hasSize(2);
        assertThat(labels.lines().findFirst().orElseThrow())
                .contains("\"file\":\"" + file + "\"", "\"printingId\":\"def-456\"", "\"sleeve\":\"single\"");
        mvc.perform(get("/api/scans/labels.jsonl")).andExpect(content().string(labels));

        mvc.perform(delete("/api/scans/" + id)).andExpect(status().isNoContent());
        assertThat(stored).doesNotExist();
        mvc.perform(get("/api/scans/" + id + "/image")).andExpect(status().isNotFound());
        assertThat(Files.readString(dataDir.resolve("scans").resolve(ScanService.MANIFEST)).lines()).hasSize(1);
    }

    @Test
    void rejectsWhatIsNotAPhoto() throws Exception {
        mvc.perform(multipart("/api/scans").file(photo("a,b", "text/csv"))).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/scans").file(photo("x", "image/png")).param("sleeve", "triple"))
                .andExpect(status().isBadRequest());
    }

    /** Without a card index the scanner still keeps the frame (test data) and says the index is missing. */
    @Test
    void liveFrameIsKeptAndCanBeConfirmed() throws Exception {
        var body = mvc.perform(multipart("/api/scans/live").file(photo("live frame", "image/jpeg"))
                        .param("guide", "0.1,0.1,0.8,0.8").param("sleeve", "single"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.verdict").value("NO_INDEX"))
                .andExpect(jsonPath("$.photo.source").value("live"))
                .andExpect(jsonPath("$.photo.guide").value("0.1,0.1,0.8,0.8"))
                .andExpect(jsonPath("$.photo.confirmed").value(false))
                .andReturn().getResponse().getContentAsString();
        long id = json.readTree(body).get("photo").get("id").asLong();

        mvc.perform(put("/api/scans/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"printingId\":\"abc\",\"finish\":\"foil\",\"sleeve\":\"single\",\"confirmed\":true}"))
                .andExpect(jsonPath("$.confirmed").value(true));
        // a later edit without the flag leaves it alone
        mvc.perform(put("/api/scans/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"printingId\":\"abc\",\"finish\":\"nonfoil\"}"))
                .andExpect(jsonPath("$.confirmed").value(true));
        assertThat(Files.readString(dataDir.resolve("scans").resolve(ScanService.MANIFEST)))
                .contains("\"source\":\"live\"", "\"confirmed\":true", "\"guide\":\"0.1,0.1,0.8,0.8\"");

        mvc.perform(get("/api/scans/index"))
                .andExpect(jsonPath("$.indexed").value(0))
                .andExpect(jsonPath("$.enabled").value(false));
    }
}
