package dk.renner.vault;

import dk.renner.vault.catalog.CardLinker;
import dk.renner.vault.catalog.ScryfallSync;
import dk.renner.vault.ingest.ImportResult;
import dk.renner.vault.ingest.ImportResult.Status;
import dk.renner.vault.ingest.IngestService;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.net.URISyntaxException;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regression test for the whole pipeline on a throwaway database: import fixtures (twice, to prove de-duplication),
 * link Scryfall data, add orders to the collection, and read everything back through the REST API.
 * Tests run in order and share one database.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class EndToEndTest {

    @TempDir
    static Path dataDir;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("vault.data-dir", () -> dataDir.toString());
        r.add("vault.inbox-dir", () -> dataDir.resolve("inbox").toString());
        r.add("vault.auto-download", () -> "false");
    }

    @Autowired IngestService ingest;
    @Autowired ScryfallSync scryfall;
    @Autowired CardLinker linker;
    @Autowired dk.renner.vault.prices.PriceRepository priceRepository;
    @Autowired dk.renner.vault.prices.CurrentPrices currentPrices;
    @Autowired MockMvc mvc;
    @Autowired dk.renner.vault.sync.UserDataSnapshot snapshot;

    static Path fixture(String name) {
        try {
            return Path.of(EndToEndTest.class.getResource("/fixtures/" + name).toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    ImportResult importFixture(String name) {
        return ingest.ingest(fixture(name), name);
    }

    @Test
    @Order(1)
    void importsOrdersAndDeduplicates() {
        var first = importFixture("orders-a.csv");
        assertThat(first.status()).isEqualTo(Status.IMPORTED);
        assertThat(first.newRecords()).isEqualTo(2);

        var again = importFixture("orders-a.csv");
        assertThat(again.status()).isEqualTo(Status.DUPLICATE);
        assertThat(again.message()).contains("Identical file already imported");

        var overlapping = importFixture("orders-b-overlapping.csv");
        assertThat(overlapping.status()).isEqualTo(Status.PARTLY_DUPLICATE);
        assertThat(overlapping.newRecords()).isEqualTo(1);
        assertThat(overlapping.duplicateRecords()).isEqualTo(1);
    }

    @Test
    @Order(2)
    void importsPriceGuidesOncePerDay() {
        assertThat(importFixture("guide-2026-07-01.json").status()).isEqualTo(Status.IMPORTED);
        assertThat(importFixture("guide-2026-07-05.json").status()).isEqualTo(Status.IMPORTED);
        var sameDay = importFixture("guide-2026-07-05-second-download.json");
        assertThat(sameDay.status()).isEqualTo(Status.DUPLICATE);
        assertThat(sameDay.message()).contains("2026-07-05 were already imported");
    }

    @Test
    @Order(3)
    void importsCatalogAndScryfallAndLinks() {
        assertThat(importFixture("products.json").newRecords()).isEqualTo(6);
        assertThat(scryfall.importFile(fixture("scryfall.jsonl"))).isEqualTo(5);
        linker.rebuild();
    }

    @Test
    @Order(4)
    void unknownFilesAreSkipped() {
        assertThat(ingest.ingest(fixture("scryfall.jsonl"), "scryfall.jsonl").status()).isEqualTo(Status.SKIPPED);
    }

    @Test
    @Order(5)
    void cardDetailHasArtPrintingsAndPurchases() throws Exception {
        mvc.perform(get("/api/cards/5001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.card.name").value("Lightning Bolt"))
                .andExpect(jsonPath("$.card.matchType").value("EXACT"))
                .andExpect(jsonPath("$.card.imageNormal").value("https://img.example/bolt-normal.jpg"))
                .andExpect(jsonPath("$.card.trend").value(200))
                .andExpect(jsonPath("$.details.oracleText").value(containsString("3 damage")))
                .andExpect(jsonPath("$.details.cardBack")
                        .value("https://backs.scryfall.io/large/0/a/0aeebaf5-8c7d-4636-9e82-8c27447861f7.jpg"))
                .andExpect(jsonPath("$.printings", hasSize(3))) // 5001, 5004 and the unlisted 5006; never the Art Series card
                .andExpect(jsonPath("$.purchases[0].unitPriceCents").value(49));

        // No Cardmarket id on Scryfall: linked by name, preferring the same set
        mvc.perform(get("/api/cards/5003"))
                .andExpect(jsonPath("$.card.matchType").value("NAME"))
                .andExpect(jsonPath("$.card.imageNormal").value("https://img.example/narwhal-front.jpg"))
                .andExpect(jsonPath("$.details.imageBack").value("https://img.example/narwhal-back.jpg"));

        // A printing Scryfall doesn't list (e.g. a special promo) borrows the regular printing's art,
        // not a promo/borderless one and never an Art Series card
        mvc.perform(get("/api/cards/5006"))
                .andExpect(jsonPath("$.card.matchType").value("NAME"))
                .andExpect(jsonPath("$.card.imageNormal").value("https://img.example/bolt2-normal.jpg"));
    }

    @Test
    @Order(6)
    void historyFillsGapsAndMarksEstimates() throws Exception {
        mvc.perform(get("/api/cards/5001/history"))
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[0].trend").value(100))
                .andExpect(jsonPath("$[2].trend").value(150))
                .andExpect(jsonPath("$[2].estimated").value(true))
                .andExpect(jsonPath("$[4].trend").value(200))
                .andExpect(jsonPath("$[4].estimated").value(false));

        mvc.perform(get("/api/cards/5001/history").param("fill", "false")).andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    @Order(7)
    void searchFindsMtgOnlyAndCollapsesPrintings() throws Exception {
        mvc.perform(get("/api/cards/search").param("q", "bolt"))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].setName").value("Test Set Two")); // newest printing represents the card
        mvc.perform(get("/api/cards/search").param("q", "bolt").param("unique", "false"))
                .andExpect(jsonPath("$", hasSize(3))); // the Art Series product is hidden
        mvc.perform(get("/api/cards/search").param("q", "art series")).andExpect(jsonPath("$", hasSize(0)));

        // Price sorts: the cheapest priced printing represents the card, and unpriced printings are left out
        mvc.perform(get("/api/cards/search").param("q", "bolt").param("sort", "PRICE_DESC"))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].idProduct").value(5001));
        mvc.perform(get("/api/cards/search").param("q", "bolt").param("sort", "PRICE_ASC").param("unique", "false"))
                .andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(get("/api/cards/search").param("q", "ditto")).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @Order(8)
    void addsOrderCardsToCollectionOnlyOnce() throws Exception {
        // 3 MTG singles are pending: bolt x2, swamp foil, narwhal. Sleeves (not a single) and Ditto (not MTG) are not.
        mvc.perform(get("/api/collection/pending"))
                .andExpect(jsonPath("$.lines").value(3))
                .andExpect(jsonPath("$.cards").value(4));

        mvc.perform(post("/api/collection/pending/accept").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(jsonPath("$.added").value(3));
        mvc.perform(post("/api/collection/pending/accept").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(jsonPath("$.added").value(0));
        mvc.perform(get("/api/collection/pending")).andExpect(jsonPath("$.lines").value(0));
    }

    @Test
    @Order(81)
    void searchFiltersByOwnedRarityPriceAndRelease() throws Exception {
        mvc.perform(get("/api/cards/search").param("q", "bolt").param("unique", "false").param("owned", "OWNED"))
                .andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].idProduct").value(5001));
        mvc.perform(get("/api/cards/search").param("q", "bolt").param("unique", "false").param("owned", "UNOWNED"))
                .andExpect(jsonPath("$", hasSize(2)));
        // owned + one per card: the card is shown by the printing you own, not its newest one
        mvc.perform(get("/api/cards/search").param("q", "bolt").param("owned", "OWNED"))
                .andExpect(jsonPath("$[0].idProduct").value(5001));
        mvc.perform(get("/api/cards/search").param("q", "bolt").param("rarity", "rare,mythic"))
                .andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/api/cards/search").param("q", "bolt").param("rarity", "common").param("unique", "false"))
                .andExpect(jsonPath("$[*].idProduct", hasItems(5001, 5004)));
        mvc.perform(get("/api/cards/search").param("q", "bolt").param("unique", "false").param("minPrice", "150"))
                .andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(get("/api/cards/search").param("q", "bolt").param("unique", "false").param("maxPrice", "150"))
                .andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/api/cards/search").param("q", "bolt").param("unique", "false").param("releasedTo", "2000-01-01"))
                .andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].idProduct").value(5001));
        // filters work without a name too
        mvc.perform(get("/api/cards/search").param("owned", "OWNED").param("unique", "false"))
                .andExpect(jsonPath("$", hasSize(3)));
    }

    @Test
    @Order(9)
    void collectionIsValuedWithFoilPrices() throws Exception {
        // bolt 2 x 2.00, swamp foil 1 x 12.00, narwhal 1 x 6.00 = 22.00
        mvc.perform(get("/api/collection/summary"))
                .andExpect(jsonPath("$.cards").value(4))
                .andExpect(jsonPath("$.valueCents").value(2200))
                .andExpect(jsonPath("$.paidCents").value(2 * 49 + 1149 + 300))
                .andExpect(jsonPath("$.pricedValueCents").value(2200));

        mvc.perform(get("/api/collection/value-history"))
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[0].valueCents").value(2 * 100 + 1000 + 300))
                .andExpect(jsonPath("$[4].valueCents").value(2200));

        // Each row lists its copies with the order date, so the UI can filter by when they were bought
        mvc.perform(get("/api/collection"))
                .andExpect(jsonPath("$[?(@.card.idProduct == 5003)].copies[0].acquiredOn").value(contains("2026-06-06")))
                .andExpect(jsonPath("$[?(@.card.idProduct == 5003)].copies[0].unitPriceCents").value(contains(300)));
    }

    @Test
    @Order(9)
    void gainOnlyCountsCopiesWithAPurchasePrice() throws Exception {
        // an opened or traded narwhal (6.00, no purchase price) adds to the value but not to paid or gain
        String body = mvc.perform(post("/api/collection/items").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idProduct\":5003,\"quantity\":1,\"foil\":false}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(body.replaceAll("\\D", ""));
        mvc.perform(get("/api/collection/summary"))
                .andExpect(jsonPath("$.valueCents").value(2800))
                .andExpect(jsonPath("$.paidCents").value(2 * 49 + 1149 + 300))
                .andExpect(jsonPath("$.pricedValueCents").value(2200));
        mvc.perform(delete("/api/collection/items/" + id)).andExpect(status().isNoContent());
    }

    @Test
    @Order(9)
    void cardValueIsTheHigherOfTrendAndLow() throws Exception {
        // a spike: the cheapest copy (low 7.50) is already above the lagging trend (6.00)
        jdbc.sql("UPDATE price_point SET low = 750 WHERE id_product = 5003 AND guide_date = '2026-07-05'").update();
        currentPrices.refresh();
        mvc.perform(get("/api/cards/5003"))
                .andExpect(jsonPath("$.card.trend").value(600))
                .andExpect(jsonPath("$.card.value").value(750))
                .andExpect(jsonPath("$.card.valuePrev").value(300));  // 07-01: trend 3.00 > low 2.00
        mvc.perform(get("/api/collection/summary")).andExpect(jsonPath("$.valueCents").value(2200 - 600 + 750));
        // usually low is below trend (foreign or played copies), and the trend is the value
        jdbc.sql("UPDATE price_point SET low = 200 WHERE id_product = 5003 AND guide_date = '2026-07-05'").update();
        currentPrices.refresh();
        mvc.perform(get("/api/cards/5003")).andExpect(jsonPath("$.card.value").value(600));

        // no trend: a lone low can be a placeholder listing (pre-release cards at 100,000 EUR), so it is no value
        jdbc.sql("UPDATE price_point SET trend = NULL, low = 10000000 WHERE id_product = 5003 AND guide_date = '2026-07-05'").update();
        currentPrices.refresh();
        mvc.perform(get("/api/collection/summary")).andExpect(jsonPath("$.valueCents").value(2200 - 600));
        mvc.perform(get("/api/collection/value-history")).andExpect(jsonPath("$[4].valueCents").value(2200 - 600));
        jdbc.sql("UPDATE price_point SET trend = 600, low = 200 WHERE id_product = 5003 AND guide_date = '2026-07-05'").update();
        currentPrices.refresh();
    }

    @Test
    @Order(10)
    void manualItemsCanBeAddedEditedAndRemoved() throws Exception {
        String body = mvc.perform(post("/api/collection/items").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idProduct\":5004,\"quantity\":1,\"foil\":false}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(body.replaceAll("\\D", ""));
        mvc.perform(put("/api/collection/items/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\":3,\"condition\":\"NM\",\"note\":\"from a friend\"}")).andExpect(status().isOk());
        mvc.perform(delete("/api/collection/items/" + id)).andExpect(status().isNoContent());
        mvc.perform(delete("/api/collection/items/" + id)).andExpect(status().isNotFound());
    }

    @Test
    @Order(11)
    void moversCompareLatestWithAWeekBefore() throws Exception {
        mvc.perform(get("/api/market/movers").param("minCents", "100"))
                .andExpect(jsonPath("$.from").value("2026-07-01"))
                .andExpect(jsonPath("$.to").value("2026-07-05"))
                .andExpect(jsonPath("$.risers[0].card.idProduct").value(anyOf(is(5001), is(5003))))
                .andExpect(jsonPath("$.risers[0].changePct").value(100.0));
        // both fixture cards with prices are printed before 8th Edition (1993, 1995)
        mvc.perform(get("/api/market/movers").param("minCents", "100").param("era", "MODERN"))
                .andExpect(jsonPath("$.risers").isEmpty());
        mvc.perform(get("/api/market/movers").param("minCents", "100").param("era", "PRE_MODERN"))
                .andExpect(jsonPath("$.risers[0].card.idProduct").value(anyOf(is(5001), is(5003))));
    }

    @Test
    @Order(11)
    void moversUseTheCardValue() throws Exception {
        // a spike the lagging trend (6.00) hasn't caught up with: the cheapest copy is already 9.00
        jdbc.sql("UPDATE price_point SET low = 900 WHERE id_product = 5003 AND guide_date = '2026-07-05'").update();
        mvc.perform(get("/api/market/movers").param("minCents", "100"))
                .andExpect(jsonPath("$.risers[0].card.idProduct").value(5003))
                .andExpect(jsonPath("$.risers[0].toCents").value(900))
                .andExpect(jsonPath("$.risers[0].changePct").value(200.0));
        jdbc.sql("UPDATE price_point SET low = 200 WHERE id_product = 5003 AND guide_date = '2026-07-05'").update();
    }

    @Test
    @Order(12)
    void backupSnapshotRestoresExactly() throws Exception {
        var files = snapshot.export();
        assertThat(files.get("collection.jsonl").lines()).hasSize(3);
        assertThat(files.get("orders.jsonl")).contains("\"orderId\":\"1000000002\"").doesNotContain("Other Street");

        // Restoring an empty backup clears orders, collection and the order-file records...
        snapshot.restore(java.util.Map.of());
        mvc.perform(get("/api/collection/summary")).andExpect(jsonPath("$.cards").value(0));
        // ...so the same order file can be imported again
        assertThat(importFixture("orders-a.csv").status()).isEqualTo(Status.IMPORTED);

        snapshot.restore(files);
        assertThat(snapshot.export()).isEqualTo(files);
        mvc.perform(get("/api/collection/summary")).andExpect(jsonPath("$.cards").value(4));
    }

    @Test
    @Order(13)
    void refundedOrdersLeaveTheCollectionUntilUnmarked() throws Exception {
        // order 1000000002 holds the Narwhal (5003)
        mvc.perform(put("/api/orders/1000000002/status").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"REFUNDED\",\"note\":\"fake cards\"}"))
                .andExpect(jsonPath("$.order.status").value("REFUNDED"))
                .andExpect(jsonPath("$.order.statusNote").value("fake cards"))
                .andExpect(jsonPath("$.lines[0].inCollection").value(1));
        mvc.perform(get("/api/collection/summary")).andExpect(jsonPath("$.cards").value(3));
        mvc.perform(get("/api/cards/search").param("q", "narwhal").param("owned", "OWNED")).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/api/cards/5003")).andExpect(jsonPath("$.owned", hasSize(0)))
                .andExpect(jsonPath("$.purchases[0].orderStatus").value("REFUNDED"));
        assertThat(snapshot.export().get("orders.jsonl")).contains("\"status\":\"REFUNDED\"");

        mvc.perform(put("/api/orders/1000000002/status").contentType(MediaType.APPLICATION_JSON).content("{\"status\":null}"))
                .andExpect(jsonPath("$.order.status").doesNotExist());
        mvc.perform(get("/api/collection/summary")).andExpect(jsonPath("$.cards").value(4));
        mvc.perform(put("/api/orders/nope/status").contentType(MediaType.APPLICATION_JSON).content("{\"status\":null}"))
                .andExpect(status().isNotFound());
    }

    @Test
    @Order(14)
    void pinnedPrintingsOverrideTheLinkerAndAreBackedUp() throws Exception {
        // 5006 has no Cardmarket id on Scryfall and its expansion has no anchor: borrowed art by name
        mvc.perform(get("/api/cards/5006"))
                .andExpect(jsonPath("$.card.linkMethod").value("NAME_ONLY"))
                .andExpect(jsonPath("$.card.linkNote").isNotEmpty());
        mvc.perform(get("/api/cards/5006/candidates"))
                .andExpect(jsonPath("$[*].id", hasItem("aaaaaaaa-0000-0000-0000-000000000006")))
                .andExpect(jsonPath("$[*].setCode", not(hasItem("ats")))); // never Art Series
        mvc.perform(get("/api/card-data")).andExpect(jsonPath("$.methods[*].method", hasItem("NAME_ONLY")));

        mvc.perform(put("/api/cards/5006/link").contentType(MediaType.APPLICATION_JSON)
                .content("{\"scryfallId\":\"aaaaaaaa-0000-0000-0000-000000000006\",\"note\":\"checked the card\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/cards/5006"))
                .andExpect(jsonPath("$.card.linkMethod").value("MANUAL"))
                .andExpect(jsonPath("$.card.matchType").value("EXACT"))
                .andExpect(jsonPath("$.card.setCode").value("ppr"));
        mvc.perform(put("/api/cards/5006/link").contentType(MediaType.APPLICATION_JSON).content("{\"scryfallId\":\"nope\"}"))
                .andExpect(status().isBadRequest());

        // The pin is user data: it goes in the backup and survives a restore
        var files = snapshot.export();
        assertThat(files.get("card-links.jsonl")).contains("aaaaaaaa-0000-0000-0000-000000000006").contains("checked the card");
        mvc.perform(delete("/api/cards/5006/link")).andExpect(status().isNoContent());
        mvc.perform(get("/api/cards/5006")).andExpect(jsonPath("$.card.linkMethod").value("NAME_ONLY"));
        assertThat(snapshot.export()).doesNotContainKey("card-links.jsonl");
        snapshot.restore(files);
        linker.rebuild();
        mvc.perform(get("/api/cards/5006")).andExpect(jsonPath("$.card.linkMethod").value("MANUAL"));
        mvc.perform(delete("/api/cards/5006/link"));
    }

    @Autowired org.springframework.jdbc.core.simple.JdbcClient jdbc;

    @Test
    @Order(15)
    void cardmarketsCollectorNumberSettlesSplitListings() throws Exception {
        // Cardmarket sells Lightning Bolt #101 of set 1 a second time (say, etched foil) as "Lightning Bolt (V.2)";
        // Scryfall's #101 already carries the first product's id. The order file's number ties it to that printing.
        jdbc.sql("INSERT INTO cm_product (id_product, name, id_expansion) VALUES (5007, 'Lightning Bolt (V.2)', 1)").update();
        jdbc.sql("""
                INSERT INTO order_line (order_id, line_no, id_product, quantity, name, expansion, collector_number, rarity,
                    foil, unit_price_cents, kind, raw_description)
                VALUES ('1000000002', 99, 5007, 1, 'Lightning Bolt (V.2)', 'Test Set', '101', 'Common', 1, 300, 'SINGLE', 'test')""").update();
        linker.rebuild();
        mvc.perform(get("/api/cards/5007"))
                .andExpect(jsonPath("$.card.linkMethod").value("SAME_NUMBER"))
                .andExpect(jsonPath("$.card.setCode").value("tst"))
                .andExpect(jsonPath("$.card.collectorNumber").value("101"))
                .andExpect(jsonPath("$.card.linkNote").value(containsString("#101")));

        // Without a usable number: the set has one Lightning Bolt and 5001 already holds its id, so it's a second listing
        jdbc.sql("UPDATE order_line SET collector_number = '999' WHERE id_product = 5007").update();
        linker.rebuild();
        mvc.perform(get("/api/cards/5007")).andExpect(jsonPath("$.card.linkMethod").value("OTHER_LISTING"));

        jdbc.sql("DELETE FROM order_line WHERE id_product = 5007").update();
        jdbc.sql("DELETE FROM cm_product WHERE id_product = 5007").update();
        linker.rebuild();
    }

    @Test
    @Order(16)
    void foilOnlyPrintingsShowNoNonFoilPrice() throws Exception {
        // Cardmarket's guide has a non-foil trend for 5001 (2,00); if Scryfall says the printing only comes in foil,
        // that number is noise and the foil trend (8,00) is the price, also in the collection's value.
        jdbc.sql("UPDATE scryfall_card SET finishes = 'foil,etched' WHERE id = 'aaaaaaaa-0000-0000-0000-000000000001'").update();
        linker.rebuild();
        mvc.perform(get("/api/cards/5001"))
                .andExpect(jsonPath("$.card.trend").doesNotExist())
                .andExpect(jsonPath("$.card.low").doesNotExist())
                .andExpect(jsonPath("$.card.trendFoil").value(800));
        mvc.perform(get("/api/cards/5001/history")).andExpect(jsonPath("$[*].trend", everyItem(nullValue())));

        jdbc.sql("UPDATE scryfall_card SET finishes = 'nonfoil,foil' WHERE id = 'aaaaaaaa-0000-0000-0000-000000000001'").update();
        linker.rebuild();
        mvc.perform(get("/api/cards/5001")).andExpect(jsonPath("$.card.trend").value(200));
    }

    @Test
    @Order(17)
    void bannedCardsTokensAndNonCards() throws Exception {
        jdbc.sql("""
                INSERT INTO cm_product (id_product, name, id_expansion) VALUES
                    (5101, 'Crusade', 1), (5102, 'Soldier Token (White 1/1)', 1), (5103, 'Magic Online Code (Something)', 1)""").update();
        jdbc.sql("""
                INSERT INTO scryfall_card (id, oracle_id, cardmarket_id, name, set_code, set_name, collector_number, image_normal, scryfall_uri)
                VALUES ('bbbbbbbb-0000-0000-0000-000000000001', 'crusade-oracle', 5101, 'Crusade', 'tst', 'Test Set', '1',
                        'https://img.example/crusade.jpg', 'https://scryfall.example/crusade')""").update();
        linker.rebuild();
        // Banned in 2020: kept, but no art and no Scryfall details or link
        mvc.perform(get("/api/cards/5101"))
                .andExpect(jsonPath("$.card.linkMethod").value("WITHDRAWN"))
                .andExpect(jsonPath("$.card.imageNormal").doesNotExist())
                .andExpect(jsonPath("$.details.scryfallUri").doesNotExist());
        // Tokens and things that aren't cards are hidden from search
        mvc.perform(get("/api/cards/search").param("q", "token").param("unique", "false")).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/api/cards/search").param("q", "online code").param("unique", "false")).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/api/cards/search").param("q", "crusade")).andExpect(jsonPath("$", hasSize(1)));

        jdbc.sql("DELETE FROM scryfall_card WHERE id = 'bbbbbbbb-0000-0000-0000-000000000001'").update();
        jdbc.sql("DELETE FROM cm_product WHERE id_product IN (5101, 5102, 5103)").update();
        linker.rebuild();
    }

    @Test
    @Order(18)
    void finishSplitListingsGetOneFinishEach() throws Exception {
        // Cardmarket lists Lightning Bolt #101 twice: 5001 only ever has non-foil prices, 5008 only foil ones
        // (plus a junk non-foil "low"). Scryfall has one printing with both finishes.
        var foilTrends = jdbc.sql("SELECT guide_date, trend_foil FROM price_point WHERE id_product = 5001").query().listOfRows();
        jdbc.sql("UPDATE price_point SET trend_foil = NULL WHERE id_product = 5001").update();
        jdbc.sql("INSERT INTO cm_product (id_product, name, id_expansion) VALUES (5008, 'Lightning Bolt', 1)").update();
        jdbc.sql("""
                INSERT INTO price_point (id_product, guide_date, low, trend, low_foil, trend_foil)
                SELECT 5008, guide_date, 500, NULL, 500, 900 FROM price_point WHERE id_product = 5001""").update();
        priceRepository.rebuildEvidence();  // prices edited by hand, not imported
        linker.rebuild();
        mvc.perform(get("/api/cards/5008"))
                .andExpect(jsonPath("$.card.linkMethod").value("OTHER_LISTING"))
                .andExpect(jsonPath("$.card.low").doesNotExist())
                .andExpect(jsonPath("$.card.trendFoil").value(900))
                .andExpect(jsonPath("$.card.linkNote").value(containsString("this is the foil one")));
        mvc.perform(get("/api/cards/5001"))
                .andExpect(jsonPath("$.card.trend").value(200))
                .andExpect(jsonPath("$.card.linkNote").value(containsString("this is the non-foil one")))
                .andExpect(jsonPath("$.card.finish").value("nonfoil"))
                // printing-first: both listings belong to the one Scryfall printing
                .andExpect(jsonPath("$.listings[*].idProduct", contains(5001, 5008)))
                .andExpect(jsonPath("$.listings[1].finish").value("foil"));
        // ... and search shows that printing once, by Scryfall's own listing
        mvc.perform(get("/api/cards/search").param("q", "lightning bolt").param("unique", "false"))
                .andExpect(jsonPath("$[?(@.collectorNumber == '101')].idProduct", contains(5001)));

        jdbc.sql("DELETE FROM price_point WHERE id_product = 5008").update();
        jdbc.sql("DELETE FROM cm_product WHERE id_product = 5008").update();
        for (var r : foilTrends) {
            jdbc.sql("UPDATE price_point SET trend_foil = ? WHERE id_product = 5001 AND guide_date = ?")
                    .params(r.get("trend_foil"), r.get("guide_date")).update();
        }
        priceRepository.rebuildEvidence();
        linker.rebuild();
    }

    @Test
    @Order(19)
    void mysticalArchiveEtchedListingsFollowVersionOrder() throws Exception {
        // Cardmarket: V.1 English (6001), V.2 Japanese (6002), V.3 English etched (6003), V.4 Japanese etched (6004)
        jdbc.sql("""
                INSERT INTO scryfall_card (id, oracle_id, cardmarket_id, name, set_code, set_name, collector_number, finishes,
                    image_normal, scryfall_uri) VALUES
                ('cccccccc-0000-0000-0000-000000000048', 'harvest', 6001, 'Abundant Harvest', 'sta', 'Strixhaven Mystical Archive',
                 '48', 'nonfoil,foil,etched', 'https://img.example/48.jpg', 'https://scryfall.example/48'),
                ('cccccccc-0000-0000-0000-000000000111', 'harvest', 6002, 'Abundant Harvest', 'sta', 'Strixhaven Mystical Archive',
                 '111', 'nonfoil,foil,etched', 'https://img.example/111.jpg', 'https://scryfall.example/111')""").update();
        jdbc.sql("""
                INSERT INTO cm_product (id_product, name, id_expansion) VALUES
                    (6001, 'Abundant Harvest', 90), (6002, 'Abundant Harvest', 90),
                    (6003, 'Abundant Harvest', 90), (6004, 'Abundant Harvest', 90)""").update();
        linker.rebuild();
        mvc.perform(get("/api/cards/6003"))
                .andExpect(jsonPath("$.card.linkMethod").value("SPECIAL_FOIL"))
                .andExpect(jsonPath("$.card.collectorNumber").value("48"))
                .andExpect(jsonPath("$.card.finish").value("etched"))
                .andExpect(jsonPath("$.listings[*].idProduct", contains(6001, 6003)));
        mvc.perform(get("/api/cards/6004")).andExpect(jsonPath("$.card.collectorNumber").value("111"));

        jdbc.sql("DELETE FROM cm_product WHERE id_product BETWEEN 6001 AND 6004").update();
        jdbc.sql("DELETE FROM scryfall_card WHERE set_code = 'sta'").update();
        linker.rebuild();
    }

    @Test
    @Order(20)
    void modernHorizons2EtchedListingsGoUnderTheirRetroPrinting() throws Exception {
        // Two retro printings of Forest with an etched finish (#489, #490), each with a Scryfall-linked listing
        // (7001, 7002), and two more listings Scryfall doesn't know: the etched foils, in that order.
        jdbc.sql("""
                INSERT INTO scryfall_card (id, oracle_id, cardmarket_id, name, set_code, set_name, collector_number, finishes,
                    image_normal, scryfall_uri) VALUES
                ('dddddddd-0000-0000-0000-000000000489', 'forest', 7001, 'Forest', 'mh2', 'Modern Horizons 2',
                 '489', 'nonfoil,foil,etched', 'https://img.example/489.jpg', 'https://scryfall.example/489'),
                ('dddddddd-0000-0000-0000-000000000490', 'forest', 7002, 'Forest', 'mh2', 'Modern Horizons 2',
                 '490', 'nonfoil,foil,etched', 'https://img.example/490.jpg', 'https://scryfall.example/490')""").update();
        jdbc.sql("""
                INSERT INTO cm_product (id_product, name, id_expansion) VALUES
                    (7001, 'Forest', 91), (7002, 'Forest', 91), (7003, 'Forest', 91), (7004, 'Forest', 91)""").update();
        linker.rebuild();
        mvc.perform(get("/api/cards/7003"))
                .andExpect(jsonPath("$.card.linkMethod").value("SPECIAL_FOIL"))
                .andExpect(jsonPath("$.card.collectorNumber").value("489"))
                .andExpect(jsonPath("$.card.finish").value("etched"))
                .andExpect(jsonPath("$.listings[*].idProduct", contains(7001, 7003)));
        mvc.perform(get("/api/cards/7004")).andExpect(jsonPath("$.card.collectorNumber").value("490"));

        jdbc.sql("DELETE FROM cm_product WHERE id_product BETWEEN 7001 AND 7004").update();
        jdbc.sql("DELETE FROM scryfall_card WHERE set_code = 'mh2'").update();
        linker.rebuild();
    }

    @Test
    @Order(21)
    void startupSkipsTheRebuildWhenNothingChanged() {
        linker.rebuild();
        assertThat(linker.upToDate()).isTrue();
        jdbc.sql("INSERT INTO link_override (id_product, scryfall_id, created_at) VALUES (5003, 'aaaaaaaa-0000-0000-0000-000000000001', 'now')").update();
        assertThat(linker.upToDate()).isFalse(); // a new pin
        jdbc.sql("DELETE FROM link_override WHERE id_product = 5003").update();
        assertThat(linker.upToDate()).isTrue();
    }

    @Test
    @Order(22)
    void onlyNewCardDataMakesTheLinksStale() throws Exception {
        linker.rebuild();
        // a new price guide that only moves prices: no re-link
        var day = java.time.LocalDate.parse("2026-07-09");
        priceRepository.insertPoints(day, java.util.List.of(new dk.renner.vault.prices.PriceGuideReader.Row(
                5003, 100L, 900L, null, null, null, null, null, null, null, null, null, null)));
        assertThat(linker.upToDate()).isTrue();
        // another copy of a card you already own: no re-link
        jdbc.sql("INSERT INTO collection_item (id_product, quantity, foil, added_at) VALUES (5003, 1, 0, 'now')").update();
        assertThat(linker.upToDate()).isTrue();
        jdbc.sql("DELETE FROM collection_item WHERE added_at = 'now'").update();
        // a product's first price is evidence the rules use (new listings, special foils, split listings): re-link
        priceRepository.insertPoints(day, java.util.List.of(new dk.renner.vault.prices.PriceGuideReader.Row(
                5999, null, null, null, null, null, null, 100L, 1500L, null, null, null, null)));
        assertThat(linker.upToDate()).isFalse();

        jdbc.sql("DELETE FROM price_point WHERE guide_date = '2026-07-09'").update();
        priceRepository.rebuildEvidence();
        linker.rebuild();
    }
}
