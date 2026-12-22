package dk.renner.vault.scans;

import dk.renner.vault.AppTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.nio.file.Files;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** The scanner's sessions, the add-to-collection list and the phone's log, over HTTP. */
class ScanListApiTest extends AppTest {
    @Autowired ScanService scans;
    @Autowired ScanImport toAdd;

    private long waiting(String printing, long session) {
        jdbc.sql("""
                INSERT INTO scan_photo (file, sha256, content_type, bytes, taken_at, printing_id, source, import_state, session_id)
                VALUES (hex(randomblob(8)), hex(randomblob(8)), 'image/jpeg', 1, '2026-12-18T00:00:00Z', ?, 'live', 'pending', ?)""")
                .params(printing, session).update();
        return jdbc.sql("SELECT MAX(id) FROM scan_photo").query(Long.class).single();
    }

    @Test
    void sessions() throws Exception {
        jdbc.sql("DELETE FROM scan_photo").update();
        jdbc.sql("DELETE FROM scan_session").update();
        mvc.perform(get("/api/scans/sessions/current")).andExpect(status().isNoContent());
        long id = read(withJson(post("/api/scans/sessions"), "{\"name\":\" Gix \"}")).get("id").asLong();
        String url = "/api/scans/sessions/" + id;
        mvc.perform(get("/api/scans/sessions/current")).andExpect(jsonPath("$.name").value("Gix"));
        waiting(null, id);

        mvc.perform(withJson(patch(url), "{\"name\":\"Gix deck\",\"ended\":true}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Gix deck")).andExpect(jsonPath("$.endedAt").isNotEmpty())
                .andExpect(jsonPath("$.pending").value(1));
        mvc.perform(withJson(patch(url), "{\"name\":\" \"}")).andExpect(status().isBadRequest()).andExpect(status().reason("A session needs a name"));
        mvc.perform(withJson(patch("/api/scans/sessions/999"), "{}")).andExpect(status().isNotFound());
        mvc.perform(post("/api/scans/sessions")).andExpect(jsonPath("$.name", startsWith("Scan session ")));
        mvc.perform(get("/api/scans/sessions")).andExpect(jsonPath("$", hasSize(2))).andExpect(jsonPath("$[1].id").value(id));

        mvc.perform(delete(url)).andExpect(jsonPath("$.dropped").value(1));
        mvc.perform(delete(url)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/scans/sessions/earlier")).andExpect(jsonPath("$.dropped").value(0));
        mvc.perform(delete("/api/scans/sessions/abc")).andExpect(status().isBadRequest()).andExpect(status().reason("Not a session: abc"));
    }

    @Test
    void addingFromTheList() throws Exception {
        jdbc.sql("""
                INSERT INTO product (id_product, name, match_type, is_mtg, scryfall_id, printing_id)
                VALUES (70, 'Bear', 'EXACT', 1, 'bear', 'bear')""").update();
        long session = read(post("/api/scans/sessions")).get("id").asLong();
        long add = waiting("bear", session), drop = waiting("bear", session), unknown = waiting(null, session);
        mvc.perform(get("/api/scans/to-add"))
                .andExpect(jsonPath("$[*].photo.id", hasItems((int) add, (int) drop, (int) unknown)));

        mvc.perform(withJson(post("/api/scans/to-add/accept"), "{\"add\":[" + add + "],\"skip\":[" + add + "]}"))
                .andExpect(status().isBadRequest()).andExpect(status().reason(startsWith("Both added and skipped: ")));
        mvc.perform(withJson(post("/api/scans/to-add/accept"), "{\"add\":[" + add + "],\"deck\":{\"deckId\":999}}"))
                .andExpect(status().isBadRequest()).andExpect(status().reason("No such deck"));
        // refused as a whole: the card is still waiting
        mvc.perform(get("/api/scans/to-add")).andExpect(jsonPath("$[*].photo.id", hasItem((int) add)));

        mvc.perform(withJson(post("/api/scans/to-add/accept"), "{\"add\":[" + add + "," + unknown + "],\"skip\":null}"))
                .andExpect(jsonPath("$.added").value(1)).andExpect(jsonPath("$.notAdded", contains((int) unknown)));
        mvc.perform(post("/api/scans/to-add/" + drop + "/skip")).andExpect(status().isNoContent());
        // only a scan without a card is left waiting
        mvc.perform(get("/api/scans/to-add")).andExpect(jsonPath("$[*].photo.id", contains((int) unknown)))
                .andExpect(jsonPath("$[0].problem").value("Pick the card"));
        mvc.perform(withJson(put("/api/scans/" + unknown), "{\"finish\":\"shiny\"}")).andExpect(status().isBadRequest());
        mvc.perform(withJson(put("/api/scans/999999"), "{}")).andExpect(status().isNotFound());
    }

    @Test
    void anOpenVersionIsAskedUntilOneIsPicked() throws Exception {
        for (String id : new String[]{"regular", "promo"}) {
            jdbc.sql("INSERT INTO scryfall_card (id, oracle_id, name, set_code, set_name, collector_number, finishes, image_normal) VALUES (?, 'o', 'Bear', ?, 'Set', '1', 'nonfoil,foil', 'x.jpg')")
                    .params(id, id).update();
        }
        long session = read(post("/api/scans/sessions")).get("id").asLong();
        long kept = waiting("regular", session), changed = waiting("regular", session);
        for (long id : new long[]{kept, changed}) scans.askVersion(id, List.of("regular", "promo"));
        String versions = "$[?(@.photo.id == %d)].versions[*].id";
        mvc.perform(get("/api/scans/to-add")).andExpect(jsonPath(versions.formatted(kept), contains("regular", "promo")));

        // picking a finish isn't an answer to which version
        mvc.perform(withJson(put("/api/scans/" + kept), "{\"printingId\":\"regular\",\"finish\":\"foil\",\"confirmed\":true}"));
        mvc.perform(get("/api/scans/to-add")).andExpect(jsonPath(versions.formatted(kept), hasSize(2)));

        mvc.perform(withJson(put("/api/scans/" + kept), "{\"printingId\":\"regular\",\"versionPicked\":true}"));
        mvc.perform(withJson(put("/api/scans/" + changed), "{\"printingId\":\"promo\"}"));
        mvc.perform(get("/api/scans/to-add")).andExpect(jsonPath(versions.formatted(kept), empty()))
                .andExpect(jsonPath(versions.formatted(changed), empty()));
        toAdd.skip(kept);
        toAdd.skip(changed);
    }

    @Test
    void phoneLogIsAppended() throws Exception {
        for (String lines : new String[]{"one\r\ntwo", "  ", "three"}) {
            mvc.perform(post("/api/scans/live/log").contentType(MediaType.TEXT_PLAIN).content(lines)).andExpect(status().isNoContent());
        }
        assertThat(Files.readString(dataDir.resolve("scans/phone-log.txt")).lines().filter(l -> !l.startsWith("# received ")))
                .containsExactly("one", "two", "three");
        mvc.perform(post("/api/scans/live/log").contentType(MediaType.TEXT_PLAIN).content("x".repeat(200_001)))
                .andExpect(status().is(413));
    }
}
