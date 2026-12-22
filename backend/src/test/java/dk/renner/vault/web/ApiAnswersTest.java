package dk.renner.vault.web;

import dk.renner.vault.AppTest;
import dk.renner.vault.catalog.CardLinker;
import dk.renner.vault.catalog.ScryfallSync;
import dk.renner.vault.ingest.IngestService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * What each endpoint answers around the edges: the exact status and message for bad input (the pages show these), and
 * the plain reads EndToEndTest has no reason to touch.
 */
class ApiAnswersTest extends AppTest {
    static final String BOLT = "aaaaaaaa-0000-0000-0000-000000000001", BOLT2 = "aaaaaaaa-0000-0000-0000-000000000004";

    @Autowired IngestService ingest;
    @Autowired ScryfallSync scryfall;
    @Autowired CardLinker linker;

    @BeforeEach
    void cards() {
        if (jdbc.sql("SELECT COUNT(*) FROM product").query(Integer.class).single() > 0) return;
        for (String f : new String[]{"orders-a.csv", "guide-2026-07-01.json", "guide-2026-07-05.json", "products.json"}) {
            ingest.ingest(fixture(f), f);
        }
        scryfall.importFile(fixture("scryfall.jsonl"));
        linker.rebuild();
    }

    /** Refused with {@code {"message": ...}} as the body. */
    private void refusedInBody(MockHttpServletRequestBuilder request, String message) throws Exception {
        mvc.perform(request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(message));
    }

    /** Refused through Spring's own error answer, which carries the message too. */
    private void refused(MockHttpServletRequestBuilder request, int status, String message) throws Exception {
        mvc.perform(request).andExpect(status().is(status)).andExpect(status().reason(message));
    }

    private ResultActions ok(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andExpect(status().is2xxSuccessful());
    }

    @Test
    void cardsAndSearch() throws Exception {
        refused(get("/api/cards/1"), 404, "Unknown product 1");
        refusedInBody(get("/api/cards/search").param("q", "r:x"), "Unknown rarity \"x\". Use common, uncommon, rare, mythic, special or bonus");
        refusedInBody(get("/api/cards/owned-matches").param("q", "mv:x"),
                "Mana value must be a number, like mv:3, mv:2-4 or mv<=2 (got \"x\")");
        refusedInBody(withJson(put("/api/cards/5001/link"), "{\"scryfallId\":\"nope\"}"), "Unknown Scryfall card");
        ok(get("/api/cards/5001/history")).andExpect(jsonPath("$[0]", hasKey("trendFoil"))).andExpect(jsonPath("$[0]", hasKey("avg30")));
        ok(get("/api/cards/5001/history").param("fill", "false")).andExpect(jsonPath("$", hasSize(2)));
        ok(get("/api/cards/5001/history")).andExpect(jsonPath("$", hasSize(5)));
        ok(get("/api/cards/5001/history").param("days", "2")).andExpect(jsonPath("$[-1].date").value("2026-07-05"));
    }

    @Test
    void cardData() throws Exception {
        ok(get("/api/card-data")).andExpect(jsonPath("$.expansions", not(empty())));
        ok(get("/api/card-data/products").param("expansion", "3")).andExpect(jsonPath("$[*].idProduct", contains(5003)));
        ok(get("/api/cards/5003/candidates")).andExpect(jsonPath("$[*].name", hasItem("Narwhal")));
    }

    @Test
    void ordersAndTheirLines() throws Exception {
        ok(get("/api/orders"))
                .andExpect(jsonPath("$[*].orderId", contains("1000000002", "1000000001"))) // newest first
                .andExpect(jsonPath("$[1].sellerUsername").value("TestSellerOne"))
                .andExpect(jsonPath("$[1].totalCents").value(1532))
                .andExpect(jsonPath("$[1].sourceFile").value("orders-a.csv"));
        ok(get("/api/orders/1000000001"))
                .andExpect(jsonPath("$.order.shippingCents").value(285))
                .andExpect(jsonPath("$.lines[*].name", contains("Lightning Bolt", "Swamp (V.1)")))
                .andExpect(jsonPath("$.lines[0].quantity").value(2))
                .andExpect(jsonPath("$.lines[1].foil").value(true));
        ok(get("/api/orders/1000000001/lines")).andExpect(jsonPath("$", hasSize(2)));
        mvc.perform(get("/api/orders/nope")).andExpect(status().isNotFound());
        ok(get("/api/orders/nope/lines")).andExpect(jsonPath("$", empty()));

        ok(withJson(put("/api/orders/1000000001/status"), "{\"status\":\"NOT_RECEIVED\",\"note\":\"   \"}"))
                .andExpect(jsonPath("$.order.status").value("NOT_RECEIVED"))
                .andExpect(jsonPath("$.order.statusNote").value(nullValue()));
        ok(withJson(put("/api/orders/1000000001/status"), "{\"status\":null,\"note\":\"dropped\"}"))
                .andExpect(jsonPath("$.order.statusNote").value(nullValue()));
        mvc.perform(withJson(put("/api/orders/1000000001/status"), "{\"status\":\"LOST\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void collectionItems() throws Exception {
        ok(get("/api/collection/pending").param("sourceFileIds", "999")).andExpect(jsonPath("$.lines").value(0));
        mvc.perform(withJson(post("/api/collection/items"), "{\"idProduct\":5001,\"quantity\":0,\"foil\":false}"))
                .andExpect(status().isBadRequest());
        long id = read(withJson(post("/api/collection/items"), "{\"idProduct\":5001,\"quantity\":2,\"foil\":true}")).get("id").asLong();
        // without a condition or date it's EX, bought today; an edit without a condition keeps the one it has
        String conditionAndDate = "SELECT condition || ' ' || acquired_on FROM collection_item WHERE id = ?";
        assertThat(jdbc.sql(conditionAndDate).param(id).query(String.class).single()).isEqualTo("EX " + LocalDate.now());
        ok(withJson(put("/api/collection/items/" + id), "{\"quantity\":3,\"condition\":\"GD\"}"));
        ok(withJson(put("/api/collection/items/" + id), "{\"quantity\":1,\"condition\":null}"));
        assertThat(jdbc.sql(conditionAndDate).param(id).query(String.class).single()).isEqualTo("GD " + LocalDate.now());
        mvc.perform(withJson(put("/api/collection/items/" + id), "{\"quantity\":0}")).andExpect(status().isBadRequest());
        ok(delete("/api/collection/items/" + id));
        mvc.perform(delete("/api/collection/items/" + id)).andExpect(status().isNotFound());
        mvc.perform(withJson(put("/api/collection/items/" + id), "{\"quantity\":1}")).andExpect(status().isNotFound());
    }

    @Test
    void decks() throws Exception {
        long deck = read(withJson(post("/api/decks"), "{\"name\":\"  \",\"format\":\"EDH\"}")).get("id").asLong();
        String url = "/api/decks/" + deck, none = "/api/decks/9999";
        ok(get(url)).andExpect(jsonPath("$.deck.name").value("Untitled deck")).andExpect(jsonPath("$.deck.format").value("commander"));
        ok(withJson(put(url), "{\"name\":\" Burn \",\"format\":\"modern\",\"description\":\"fast\"}"));
        ok(get(url)).andExpect(jsonPath("$.deck.name").value("Burn")).andExpect(jsonPath("$.deck.description").value("fast"));

        refused(withJson(post("/api/decks"), "{\"format\":\"chess\"}"), 400, "Unknown format chess");
        refused(get(none), 404, "No such deck");
        refused(get(none + "/export"), 404, "No such deck");
        refused(delete(none), 404, "No such deck");
        refused(withJson(put(none), "{\"name\":\"x\"}"), 404, "No such deck");
        refused(withJson(post(none + "/cards"), "{\"idProduct\":5001}"), 404, "No such deck");
        refused(withJson(post(url + "/cards"), "{}"), 400, "Say which card: scryfallId or idProduct");
        refused(withJson(post(url + "/cards"), "{\"idProduct\":1}"), 400,
                "That card isn't tied to a Scryfall printing, so it can't go in a deck");
        refused(withJson(post(url + "/cards"), "{\"scryfallId\":\"nope\"}"), 400, "Unknown printing nope");
        refused(withJson(post(url + "/cards"), "{\"idProduct\":5001,\"finish\":\"shiny\"}"), 400,
                "Unknown finish shiny (nonfoil, foil or etched)");
        refused(withJson(post(url + "/cards"), "{\"idProduct\":5001,\"board\":\"side\"}"), 400,
                "Unknown board side (commander, main or maybe)");

        // the printing's first finish when none is given; asking again adds copies to the same row
        long row = read(withJson(post(url + "/cards"), "{\"scryfallId\":\"" + BOLT + "\"}")).get("id").asLong();
        assertThat(read(withJson(post(url + "/cards"), "{\"scryfallId\":\"" + BOLT + "\",\"quantity\":2}")).get("id").asLong()).isEqualTo(row);
        ok(get(url)).andExpect(jsonPath("$.cards[0].quantity").value(3)).andExpect(jsonPath("$.cards[0].finish").value("nonfoil"));

        String card = url + "/cards/" + row;
        ok(withJson(patch(card), "{\"quantity\":4}"));
        ok(get(url)).andExpect(jsonPath("$.cards[0].id").value(row)).andExpect(jsonPath("$.cards[0].quantity").value(4));
        refused(withJson(patch(card), "{\"scryfallId\":\"nope\"}"), 400, "Unknown printing nope");
        refused(withJson(patch(card), "{\"board\":\"side\"}"), 400, "Unknown board side (commander, main or maybe)");
        ok(withJson(patch(card), "{\"scryfallId\":\"" + BOLT2 + "\"}"));
        long moved = read(get(url)).get("cards").get(0).get("id").asLong();
        ok(get(url)).andExpect(jsonPath("$.cards[*].scryfallId", contains(BOLT2)));

        ok(withJson(patch(url + "/cards/" + moved), "{\"quantity\":0}")); // none left: off the deck
        ok(get(url)).andExpect(jsonPath("$.cards", empty()));
        refused(delete(url + "/cards/" + moved), 404, "No such card in this deck");
        refused(withJson(patch(url + "/cards/" + moved), "{\"quantity\":1}"), 404, "No such card in this deck");
        long last = read(withJson(post(url + "/cards"), "{\"idProduct\":5004}")).get("id").asLong();
        ok(delete(url + "/cards/" + last));

        ok(get("/api/decks/printings/oooooooo-0000-0000-0000-000000000001"))
                .andExpect(jsonPath("$[*].id", hasItems(BOLT, BOLT2)));
        ok(delete(url));
    }

    @Test
    void images() throws Exception {
        for (String url : new String[]{"https://example.com/a.jpg", "http://cards.scryfall.io/a.jpg", "https://cards.scryfall.io:444/a.jpg"}) {
            mvc.perform(get("/api/image").param("url", url)).andExpect(status().isBadRequest());
        }
        // already in the cache: served from disk (this name is the SHA-256 of the whole address), never downloaded
        String url = "https://cards.scryfall.io/normal/front/a/b/test.png?1783", sha = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(url.getBytes()));
        Path file = dataDir.resolve("images/cards.scryfall.io/" + sha.substring(0, 2) + "/" + sha + ".png");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "a picture");
        ok(get("/api/image").param("url", url)).andExpect(content().string("a picture"))
                .andExpect(content().contentType("image/png"))
                .andExpect(header().string("Cache-Control", "max-age=31536000, public, immutable"));
    }

    @Test
    void statusOfTheData() throws Exception {
        ok(get("/api/status")) // the Art Series card is hidden, so it isn't counted
                .andExpect(jsonPath("$.products").value(5)).andExpect(jsonPath("$.orders").value(2))
                .andExpect(jsonPath("$.prices.last").value("2026-07-05")).andExpect(jsonPath("$.busy").isArray())
                .andExpect(jsonPath("$.sync").exists());
        ok(get("/api/prices/dates")).andExpect(jsonPath("$", hasSize(2)));
    }
}
