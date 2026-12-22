package dk.renner.vault;

import com.jayway.jsonpath.JsonPath;
import dk.renner.vault.catalog.CardLinker;
import dk.renner.vault.catalog.ScryfallSync;
import dk.renner.vault.catalog.ScryfallTags;
import dk.renner.vault.ingest.ImportResult;
import dk.renner.vault.ingest.ImportResult.Status;
import dk.renner.vault.ingest.IngestService;
import dk.renner.vault.prices.CurrentPrices;
import dk.renner.vault.prices.PriceGuideReader;
import dk.renner.vault.prices.PriceRepository;
import dk.renner.vault.sync.UserDataSnapshot;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class EndToEndTest extends AppTest {
    @Autowired IngestService ingest;
    @Autowired ScryfallSync scryfall;
    @Autowired CardLinker linker;
    @Autowired PriceRepository priceRepository;
    @Autowired CurrentPrices currentPrices;
    @Autowired UserDataSnapshot snapshot;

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
                .andExpect(jsonPath("$.card.imageNormal").value("https://img.example/bolt-grid.webp"))
                .andExpect(jsonPath("$.card.imageArtCrop").value("https://img.example/bolt-art.webp"))
                .andExpect(jsonPath("$.card.artist").value("Test Artist"))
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
                .andExpect(jsonPath("$.cards", hasSize(1)))
                .andExpect(jsonPath("$.cards[0].setName").value("Test Set Two")); // newest printing represents the card
        mvc.perform(get("/api/cards/search").param("q", "bolt").param("unique", "false"))
                .andExpect(jsonPath("$.cards", hasSize(3))); // the Art Series product is hidden
        // the count is of the same rows, without the page limit
        mvc.perform(get("/api/cards/search").param("q", "bolt")).andExpect(jsonPath("$.count").value(1));
        mvc.perform(get("/api/cards/search").param("q", "bolt").param("unique", "false")).andExpect(jsonPath("$.count").value(3));
        mvc.perform(get("/api/cards/search").param("q", "x:1")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/cards/search").param("q", "art series")).andExpect(jsonPath("$.cards", hasSize(0)));

        // Price sorts: the cheapest priced printing represents the card, and unpriced printings are left out
        mvc.perform(get("/api/cards/search").param("q", "bolt").param("sort", "PRICE_DESC"))
                .andExpect(jsonPath("$.cards", hasSize(1)))
                .andExpect(jsonPath("$.cards[0].idProduct").value(5001));
        mvc.perform(get("/api/cards/search").param("q", "bolt").param("sort", "PRICE_ASC").param("unique", "false"))
                .andExpect(jsonPath("$.cards", hasSize(1)));
        mvc.perform(get("/api/cards/search").param("q", "ditto")).andExpect(jsonPath("$.cards", hasSize(0)));
    }

    @Test
    @Order(71)
    void searchUnderstandsTheQueryLanguage() throws Exception {
        // bolt: instant, {R}, mv 1, common, sets tst/ts2/ppr. narwhal: creature, blue (from its face), mv 4, rare, set old.
        mvc.perform(get("/api/cards/search").param("q", "t:instant")).andExpect(jsonPath("$.cards[*].name", contains("Lightning Bolt")));
        mvc.perform(get("/api/cards/search").param("q", "t:creature")).andExpect(jsonPath("$.cards[*].name", contains("Narwhal")));
        mvc.perform(get("/api/cards/search").param("q", "!t:creature t:instant")).andExpect(jsonPath("$.cards", hasSize(1)));
        mvc.perform(get("/api/cards/search").param("q", "d:\"3 damage\"")).andExpect(jsonPath("$.cards[*].name", contains("Lightning Bolt")));
        mvc.perform(get("/api/cards/search").param("q", "d:\"first strike\"")).andExpect(jsonPath("$.cards[*].name", contains("Narwhal")));
        mvc.perform(get("/api/cards/search").param("q", "m:1")).andExpect(jsonPath("$.cards[*].name", contains("Lightning Bolt")));
        mvc.perform(get("/api/cards/search").param("q", "m>=2")).andExpect(jsonPath("$.cards[*].name", contains("Narwhal")));
        mvc.perform(get("/api/cards/search").param("q", "c:u")).andExpect(jsonPath("$.cards[*].name", contains("Narwhal")));
        mvc.perform(get("/api/cards/search").param("q", "c<=r")).andExpect(jsonPath("$.cards[*].name", contains("Lightning Bolt")));
        mvc.perform(get("/api/cards/search").param("q", "c:m")).andExpect(jsonPath("$.cards", hasSize(0)));
        mvc.perform(get("/api/cards/search").param("q", "r:r")).andExpect(jsonPath("$.cards[*].name", contains("Narwhal")));
        mvc.perform(get("/api/cards/search").param("q", "i:ur").param("sort", "NAME"))
                .andExpect(jsonPath("$.cards[*].name", contains("Lightning Bolt", "Narwhal")));
        mvc.perform(get("/api/cards/search").param("q", "i:wub")).andExpect(jsonPath("$.cards[*].name", contains("Narwhal")));
        mvc.perform(get("/api/cards/search").param("q", "i:g")).andExpect(jsonPath("$.cards", hasSize(0)));
        mvc.perform(get("/api/cards/search").param("q", "bolt s:ts2").param("unique", "false"))
                .andExpect(jsonPath("$.cards", hasSize(1))).andExpect(jsonPath("$.cards[0].idProduct").value(5004));
        mvc.perform(get("/api/cards/search").param("q", "s:\"test set two\"").param("unique", "false"))
                .andExpect(jsonPath("$.cards[*].idProduct", contains(5004)));
        mvc.perform(get("/api/cards/search").param("q", "n:bolt c:r m<2")).andExpect(jsonPath("$.cards", hasSize(1)));
        mvc.perform(get("/api/cards/search").param("q", "m:2-4")).andExpect(jsonPath("$.cards[*].name", contains("Narwhal")));
        mvc.perform(get("/api/cards/search").param("q", "m:-1")).andExpect(jsonPath("$.cards[*].name", contains("Lightning Bolt")));
        // bolt 5001 (1993) is valued 2.00; the other bolts have no price
        mvc.perform(get("/api/cards/search").param("q", "bolt p:1.5-").param("unique", "false"))
                .andExpect(jsonPath("$.cards[*].idProduct", contains(5001)));
        mvc.perform(get("/api/cards/search").param("q", "bolt p:-1.5")).andExpect(jsonPath("$.cards", hasSize(0)));
        mvc.perform(get("/api/cards/search").param("q", "bolt y:1993").param("unique", "false"))
                .andExpect(jsonPath("$.cards[*].idProduct", contains(5001)));
        mvc.perform(get("/api/cards/search").param("q", "bolt y:2000-").param("unique", "false"))
                .andExpect(jsonPath("$.cards[*].idProduct", not(hasItem(5001))));
        // runs after the orders went into the collection: bolt 5001 is owned
        mvc.perform(get("/api/cards/search").param("q", "bolt o:y").param("unique", "false"))
                .andExpect(jsonPath("$.cards[*].idProduct", contains(5001)));
        mvc.perform(get("/api/cards/search").param("q", "bolt o:n").param("unique", "false"))
                .andExpect(jsonPath("$.cards[*].idProduct", not(hasItem(5001))));
        mvc.perform(get("/api/cards/search").param("q", "bolt o:a").param("unique", "false")).andExpect(jsonPath("$.cards", hasSize(3)));
        mvc.perform(get("/api/cards/search").param("q", "bolt is:owned").param("unique", "false"))
                .andExpect(jsonPath("$.cards[*].idProduct", contains(5001)));
        mvc.perform(get("/api/cards/search").param("q", "bolt own>=1").param("unique", "false"))
                .andExpect(jsonPath("$.cards[*].idProduct", contains(5001)));
        mvc.perform(get("/api/cards/owned-matches").param("q", "bolt")).andExpect(jsonPath("$.ids", contains(5001)))
                .andExpect(jsonPath("$.preferred", hasSize(0)));
        mvc.perform(get("/api/cards/search").param("q", "bolt").param("unique", "false").param("sort", "SET"))
                .andExpect(jsonPath("$.cards", hasSize(3)));
        mvc.perform(get("/api/cards/owned-matches").param("q", "bolt y:2000-")).andExpect(jsonPath("$.ids", not(hasItem(5001))));
        mvc.perform(get("/api/cards/owned-matches").param("q", "f:nope")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/cards/search").param("q", "bolt own:0").param("unique", "false"))
                .andExpect(jsonPath("$.cards[*].idProduct", not(hasItem(5001))));
        mvc.perform(get("/api/cards/search").param("q", "o:\"3 damage\"")).andExpect(jsonPath("$.cards[*].name", contains("Lightning Bolt")));
        mvc.perform(get("/api/cards/search").param("q", "t:instant or t:creature")).andExpect(jsonPath("$.cards", hasSize(2)));
        mvc.perform(get("/api/cards/search").param("q", "(bolt | narwhal) & !t:creature"))
                .andExpect(jsonPath("$.cards[*].name", contains("Lightning Bolt")));
        mvc.perform(get("/api/cards/search").param("q", "!(t:instant or t:creature) (bolt or narwhal)")).andExpect(jsonPath("$.cards", hasSize(0)));
        mvc.perform(get("/api/cards/search").param("q", "x:draw")
                ).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("Unknown filter")));
    }

    @Autowired ScryfallTags tags;

    @Test
    @Order(72)
    void searchAndCardPageUseCardTags() throws Exception {
        String bolt = jdbc.sql("SELECT oracle_id FROM product WHERE name = 'Lightning Bolt' LIMIT 1").query(String.class).single();
        String narwhal = jdbc.sql("SELECT oracle_id FROM product WHERE name = 'Narwhal' LIMIT 1").query(String.class).single();
        tags.store(Map.of("removal", Set.of(bolt), "burn", Set.of(bolt),
                "draw", Set.of(narwhal)));
        mvc.perform(get("/api/cards/search").param("q", "otag:removal")).andExpect(jsonPath("$.cards[*].name", contains("Lightning Bolt")));
        mvc.perform(get("/api/cards/search").param("q", "otag:draw or tag:burn")).andExpect(jsonPath("$.cards", hasSize(2)));
        mvc.perform(get("/api/cards/search").param("q", "!otag:removal narwhal")).andExpect(jsonPath("$.cards[*].name", contains("Narwhal")));
        mvc.perform(get("/api/cards/search").param("q", "otag:ramp")).andExpect(jsonPath("$.cards", hasSize(0)));
        Integer boltId = jdbc.sql("SELECT id_product FROM product WHERE name = 'Lightning Bolt' LIMIT 1").query(Integer.class).single();
        // in the order of card-tags.txt
        mvc.perform(get("/api/cards/" + boltId)).andExpect(jsonPath("$.tags", contains("removal", "burn")));
        mvc.perform(get("/api/cards/tags")).andExpect(jsonPath("$[0].name").value("removal"))
                .andExpect(jsonPath("$[0].cards").value(1));
        tags.store(Map.of());
    }

    @Test
    @Order(73)
    void searchFiltersByFormatAndGameChangers() throws Exception {
        // fixture: bolt legal in modern/legacy/vintage/commander/pauper; narwhal a game changer, banned in legacy,
        // restricted in vintage, not legal in modern
        mvc.perform(get("/api/cards/search").param("q", "legal:modern")).andExpect(jsonPath("$.cards[*].name", contains("Lightning Bolt")));
        mvc.perform(get("/api/cards/search").param("q", "l:edh")).andExpect(jsonPath("$.cards", hasSize(2)));
        mvc.perform(get("/api/cards/search").param("q", "l:vintage")).andExpect(jsonPath("$.cards", hasSize(2)));
        mvc.perform(get("/api/cards/search").param("q", "banned:legacy")).andExpect(jsonPath("$.cards[*].name", contains("Narwhal")));
        mvc.perform(get("/api/cards/search").param("q", "restricted:vintage")).andExpect(jsonPath("$.cards[*].name", contains("Narwhal")));
        mvc.perform(get("/api/cards/search").param("q", "is:gamechanger")).andExpect(jsonPath("$.cards[*].name", contains("Narwhal")));
        mvc.perform(get("/api/cards/search").param("q", "l:edh !is:gc")).andExpect(jsonPath("$.cards[*].name", contains("Lightning Bolt")));
        mvc.perform(get("/api/cards/search").param("q", "l:historic")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("Unknown format")));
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
        mvc.perform(get("/api/cards/search").param("q", "bolt is:owned").param("unique", "false"))
                .andExpect(jsonPath("$.cards", hasSize(1))).andExpect(jsonPath("$.cards[0].idProduct").value(5001));
        mvc.perform(get("/api/cards/search").param("q", "bolt !is:owned").param("unique", "false"))
                .andExpect(jsonPath("$.cards", hasSize(2)));
        // owned + one per card: the card is shown by the printing you own, not its newest one
        mvc.perform(get("/api/cards/search").param("q", "bolt is:owned"))
                .andExpect(jsonPath("$.cards[0].idProduct").value(5001));
        mvc.perform(get("/api/cards/search").param("q", "bolt (r:rare or r:mythic)"))
                .andExpect(jsonPath("$.cards", hasSize(0)));
        mvc.perform(get("/api/cards/search").param("q", "bolt r:common").param("unique", "false"))
                .andExpect(jsonPath("$.cards[*].idProduct", hasItems(5001, 5004)));
        mvc.perform(get("/api/cards/search").param("q", "bolt p:1.5-").param("unique", "false"))
                .andExpect(jsonPath("$.cards", hasSize(1)));
        mvc.perform(get("/api/cards/search").param("q", "bolt p:-1.5").param("unique", "false"))
                .andExpect(jsonPath("$.cards", hasSize(0)));
        mvc.perform(get("/api/cards/search").param("q", "bolt y:-1999").param("unique", "false"))
                .andExpect(jsonPath("$.cards", hasSize(1))).andExpect(jsonPath("$.cards[0].idProduct").value(5001));
        // filters work without a name too
        mvc.perform(get("/api/cards/search").param("q", "is:owned").param("unique", "false"))
                .andExpect(jsonPath("$.cards", hasSize(3)));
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
    void cardDetailHasLegalityAndOwnedPrintings() throws Exception {
        // a copy of the other Lightning Bolt printing shows up on 5001's page, keyed by its Scryfall printing
        String body = mvc.perform(post("/api/collection/items").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idProduct\":5004,\"quantity\":2,\"foil\":false}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(body.replaceAll("\\D", ""));
        mvc.perform(get("/api/cards/5001"))
                .andExpect(jsonPath("$.details.legalities").value(containsString("\"modern\":\"legal\"")))
                .andExpect(jsonPath("$.details.gameChanger").value(0))
                .andExpect(jsonPath("$.details.stats").value(nullValue()))
                .andExpect(jsonPath("$.ownedPrintings['aaaaaaaa-0000-0000-0000-000000000004']").value(2));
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
        // a lone seller listing the only copies at a silly price (low over 10x the trend) is ignored
        jdbc.sql("UPDATE price_point SET low = 99999 WHERE id_product = 5003 AND guide_date = '2026-07-05'").update();
        currentPrices.refresh();
        mvc.perform(get("/api/cards/5003")).andExpect(jsonPath("$.card.value").value(600));
        jdbc.sql("UPDATE price_point SET low = 200 WHERE id_product = 5003 AND guide_date = '2026-07-05'").update();
        currentPrices.refresh();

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
        snapshot.restore(Map.of());
        mvc.perform(get("/api/collection/summary")).andExpect(jsonPath("$.cards").value(0));
        // ...so the same order file can be imported again
        assertThat(importFixture("orders-a.csv").status()).isEqualTo(Status.IMPORTED);

        snapshot.restore(files);
        assertThat(snapshot.export()).isEqualTo(files);
        mvc.perform(get("/api/collection/summary")).andExpect(jsonPath("$.cards").value(4));

        // A backup from before every copy had a condition and date: a missing condition becomes EX, a missing
        // date the day the copy was added, or today when that is unknown too
        var older = new java.util.HashMap<>(files);
        older.put("collection.jsonl", """
                {"idProduct":5001,"quantity":1,"foil":0,"condition":null,"acquiredOn":null,"note":"Scanned","addedAt":"2026-12-18T12:30:58Z"}
                {"idProduct":5002,"quantity":1,"foil":0,"addedAt":"unknown"}
                {"idProduct":5003,"quantity":1,"foil":0,"condition":"","acquiredOn":"2026-02-03","addedAt":"2026-12-18T01:30:58Z"}
                """);
        snapshot.restore(older);
        assertThat(jdbc.sql("SELECT condition || ' ' || acquired_on FROM collection_item ORDER BY id").query(String.class).list())
                .containsExactly("EX 2026-12-18", "EX " + LocalDate.now(), "EX 2026-02-03");
        snapshot.restore(files);
        assertThat(snapshot.export()).isEqualTo(files);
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
        mvc.perform(get("/api/cards/search").param("q", "narwhal is:owned")).andExpect(jsonPath("$.cards", hasSize(0)));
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
        // Start without pins: migration V28 ships two real ones (4th Edition FBB Forests) that aren't in the fixtures
        jdbc.sql("DELETE FROM link_override").update();
        linker.rebuild();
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
        mvc.perform(get("/api/cards/search").param("q", "token").param("unique", "false")).andExpect(jsonPath("$.cards", hasSize(0)));
        mvc.perform(get("/api/cards/search").param("q", "online code").param("unique", "false")).andExpect(jsonPath("$.cards", hasSize(0)));
        mvc.perform(get("/api/cards/search").param("q", "crusade")).andExpect(jsonPath("$.cards", hasSize(1)));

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
                .andExpect(jsonPath("$.cards[?(@.collectorNumber == '101')].idProduct", contains(5001)));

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
        var day = LocalDate.parse("2026-07-09");
        priceRepository.insertPoints(day, List.of(new PriceGuideReader.Row(
                5003, 100L, 900L, null, null, null, null, null, null, null, null, null, null)));
        assertThat(linker.upToDate()).isTrue();
        // another copy of a card you already own: no re-link
        jdbc.sql("INSERT INTO collection_item (id_product, quantity, foil, condition, acquired_on, added_at) VALUES (5003, 1, 0, 'NM', '2026-07-09', 'now')").update();
        assertThat(linker.upToDate()).isTrue();
        jdbc.sql("DELETE FROM collection_item WHERE added_at = 'now'").update();
        // a product's first price is evidence the rules use (new listings, special foils, split listings): re-link
        priceRepository.insertPoints(day, List.of(new PriceGuideReader.Row(
                5999, null, null, null, null, null, null, 100L, 1500L, null, null, null, null)));
        assertThat(linker.upToDate()).isFalse();

        jdbc.sql("DELETE FROM price_point WHERE guide_date = '2026-07-09'").update();
        priceRepository.rebuildEvidence();
        linker.rebuild();
    }

    @Test
    @Order(30)
    void decksImportMoxfieldTextAndExportItBack() throws Exception {
        // a commander for the test deck (the shared Scryfall fixture has no legendary creature)
        jdbc.sql("""
                INSERT INTO scryfall_card (id, oracle_id, name, set_code, set_name, collector_number, released_at,
                    mana_cost, type_line, oracle_text, finishes, promo, full_art, cmc, color_identity, legalities, layout)
                VALUES ('dddddddd-0000-0000-0000-000000000001', 'oooooooo-0000-0000-0000-0000000000dd', 'Test Commander',
                    'tst', 'Test Set', '900', '2020-01-01', '{2}{R}', 'Legendary Creature — Goblin', 'Haste', 'nonfoil',
                    0, 0, 3, 'R', '{"commander":"legal","duel":"restricted"}', 'normal')""").update();

        String text = """
                1 Test Commander (TST) 900
                1 Lightning Bolt (TST) 101 *F*
                1 Narwhal
                2 Lightning Bolt (TS2) 7
                1 Not A Real Card
                1 Lightning Bolt (XYZ) 1

                SIDEBOARD:
                1 Lightning Bolt (TST) 101
                """;
        var result = mvc.perform(post("/api/decks/import").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("name", "Goblins", "text", text))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cards").value(7))
                .andExpect(jsonPath("$.problems[*].raw", contains("1 Not A Real Card")))
                .andExpect(jsonPath("$.notes[*].message", hasItem("Listed first, so taken as the commander")))
                .andExpect(jsonPath("$.notes[*].message", hasItem(startsWith("Printing XYZ 1 not found, used "))))
                .andReturn();
        long deck = ((Number) JsonPath.read(result.getResponse().getContentAsString(), "$.deckId")).longValue();

        mvc.perform(get("/api/decks/" + deck))
                .andExpect(jsonPath("$.deck.name").value("Goblins"))
                .andExpect(jsonPath("$.deck.format").value("commander"))
                .andExpect(jsonPath("$.summary.commanders", contains("Test Commander")))
                // the test commander has no picture, so the deck shows (and credits) its first card that has one
                .andExpect(jsonPath("$.summary.commanderArt").value("https://img.example/bolt-art.webp"))
                .andExpect(jsonPath("$.summary.commanderArtist").value("Test Artist"))
                .andExpect(jsonPath("$.summary.colorIdentity").value("R"))
                .andExpect(jsonPath("$.summary.cards").value(6))
                .andExpect(jsonPath("$.summary.maybe").value(1))
                .andExpect(jsonPath("$.cards[0].board").value("commander"))
                // blue card under a red commander
                .andExpect(jsonPath("$.cards[?(@.name == 'Narwhal')].outsideIdentity", contains(true)))
                // Scryfall's own Cardmarket listing prices the foil Bolt; four Bolts break the singleton rule
                .andExpect(jsonPath("$.cards[?(@.setCode == 'tst' && @.finish == 'foil')].idProduct", contains(5001)))
                .andExpect(jsonPath("$.cards[?(@.setCode == 'tst' && @.board == 'main')].tooMany", everyItem(is(true))))
                .andExpect(jsonPath("$.cards[?(@.board == 'maybe')].tooMany", contains(false)))
                .andExpect(jsonPath("$.cards[?(@.name == 'Lightning Bolt')].legal", everyItem(is(true))));

        // deck: finds the deck's cards (by name, any case, or id); bolt 5001 is owned, so !is:ownedcard leaves it out
        mvc.perform(get("/api/cards/search").param("q", "deck:goblins"))
                .andExpect(jsonPath("$.cards[*].name", hasItem("Lightning Bolt")))
                .andExpect(jsonPath("$.cards[*].name", hasItem("Narwhal")));
        mvc.perform(get("/api/cards/search").param("q", "deck:" + deck + " is:ownedcard"))
                .andExpect(jsonPath("$.cards[*].name", hasItem("Lightning Bolt")));
        mvc.perform(get("/api/cards/search").param("q", "deck:" + deck + " !is:ownedcard"))
                .andExpect(jsonPath("$.cards[*].name", not(hasItem("Lightning Bolt"))));
        mvc.perform(get("/api/cards/search").param("q", "deck:nope")).andExpect(jsonPath("$.cards", hasSize(0)));
        mvc.perform(get("/api/cards/owned-matches").param("q", "deck:Goblins"))
                .andExpect(jsonPath("$.ids", hasItem(5001)))
                .andExpect(jsonPath("$.preferred", hasItem(5001)));

        mvc.perform(get("/api/decks/" + deck + "/export"))
                .andExpect(status().isOk())
                .andExpect(result1 -> assertThat(result1.getResponse().getContentAsString())
                        .startsWith("1 Test Commander (TST) 900\n")
                        .contains("1 Lightning Bolt (TST) 101 *F*\n")
                        .contains("1 Narwhal (OLD) 20\n")
                        .endsWith("\nSIDEBOARD:\n1 Lightning Bolt (TST) 101\n"));

        // adding a search result (a Cardmarket listing) adds its printing; same printing + finish just adds copies
        mvc.perform(post("/api/decks/" + deck + "/cards").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idProduct\": 5004}"))
                .andExpect(status().isCreated());
        long ts2 = jdbc.sql("SELECT id FROM deck_card WHERE deck_id = ? AND scryfall_id = 'aaaaaaaa-0000-0000-0000-000000000004' AND board = 'main'")
                .param(deck).query(Long.class).single();
        int copies = jdbc.sql("SELECT quantity FROM deck_card WHERE id = ?").param(ts2).query(Integer.class).single();
        assertThat(copies).isGreaterThanOrEqualTo(3);
        // moving onto the maybeboard, then removing
        mvc.perform(patch("/api/decks/" + deck + "/cards/" + ts2).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"board\": \"maybe\", \"quantity\": 1}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/decks/" + deck)).andExpect(jsonPath("$.summary.maybe").value(2));
        mvc.perform(patch("/api/decks/" + deck + "/cards/" + ts2).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"board\": \"sideways\"}"))
                .andExpect(status().isNotFound()); // that row moved (merged into a new one)
        mvc.perform(post("/api/decks/" + deck + "/cards").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idProduct\": 5004, \"board\": \"sideways\"}"))
                .andExpect(status().isBadRequest());

        // Duel Commander: the same deck rules, and this commander may only be in the deck
        String asDuel = "{\"name\": \"Goblins\", \"format\": \"duel\"}", asCommander = "{\"name\": \"Goblins\", \"format\": \"commander\"}";
        mvc.perform(get("/api/decks/" + deck)).andExpect(jsonPath("$.cards[*].bannedAsCommander", everyItem(is(false))));
        mvc.perform(put("/api/decks/" + deck).contentType(MediaType.APPLICATION_JSON).content(asDuel)).andExpect(status().is2xxSuccessful());
        mvc.perform(get("/api/decks/" + deck))
                .andExpect(jsonPath("$.deck.format").value("duel"))
                .andExpect(jsonPath("$.cards[?(@.name == 'Test Commander')].bannedAsCommander", contains(true)))
                .andExpect(jsonPath("$.cards[?(@.name == 'Test Commander')].legal", contains(true)))
                .andExpect(jsonPath("$.cards[?(@.name == 'Narwhal')].outsideIdentity", contains(true)))
                .andExpect(jsonPath("$.cards[?(@.setCode == 'tst' && @.board == 'main')].tooMany", everyItem(is(true))));
        long asBoss = jdbc.sql("SELECT id FROM deck_card WHERE deck_id = ? AND board = 'commander'").param(deck).query(Long.class).single();
        mvc.perform(patch("/api/decks/" + deck + "/cards/" + asBoss).contentType(MediaType.APPLICATION_JSON).content("{\"board\": \"main\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/decks/" + deck)).andExpect(jsonPath("$.cards[*].bannedAsCommander", everyItem(is(false))));
        mvc.perform(put("/api/decks/" + deck).contentType(MediaType.APPLICATION_JSON).content(asCommander)).andExpect(status().is2xxSuccessful());

        // re-importing with replace empties the deck first
        mvc.perform(post("/api/decks/" + deck + "/import").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("text", "Commander\n1 Test Commander (TST) 900\nDeck\n1 Lightning Bolt", "replace", true))))
                .andExpect(jsonPath("$.cards").value(2));
        mvc.perform(get("/api/decks/" + deck))
                .andExpect(jsonPath("$.summary.cards").value(2))
                .andExpect(jsonPath("$.summary.maybe").value(0));
        mvc.perform(get("/api/decks"))
                .andExpect(jsonPath("$[0].deck.name").value("Goblins"));

        // decks are your data: in the backup, and restored exactly
        var files = snapshot.export();
        assertThat(files.get("decks.jsonl")).contains("\"name\":\"Goblins\"").doesNotContain("updatedAt");
        assertThat(files.get("deck-cards.jsonl")).contains("dddddddd-0000-0000-0000-000000000001").doesNotContain("addedAt");
        snapshot.restore(Map.of());
        mvc.perform(get("/api/decks")).andExpect(jsonPath("$", hasSize(0)));
        snapshot.restore(files);
        assertThat(snapshot.export()).isEqualTo(files);

        // Backups stay quiet: editing a deck changes only the lines of what changed, whatever the edit did to row
        // ids or times. Re-importing the same list (every card deleted and added again) changes nothing at all.
        long id = jdbc.sql("SELECT id FROM deck").query(Long.class).single();
        mvc.perform(post("/api/decks/" + id + "/import").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("text", "Commander\n1 Test Commander (TST) 900\nDeck\n1 Lightning Bolt", "replace", true))));
        assertThat(snapshot.export()).isEqualTo(files);
        long commander = jdbc.sql("SELECT id FROM deck_card WHERE board = 'commander'").query(Long.class).single();
        mvc.perform(patch("/api/decks/" + id + "/cards/" + commander).contentType(MediaType.APPLICATION_JSON)
                .content("{\"board\": \"maybe\"}")).andExpect(status().isOk());
        var after = snapshot.export();
        assertThat(after.get("decks.jsonl")).isEqualTo(files.get("decks.jsonl"));
        var before = files.get("deck-cards.jsonl").lines().toList();
        var now = after.get("deck-cards.jsonl").lines().toList();
        assertThat(now.stream().filter(l -> !before.contains(l)).toList()).hasSize(1).allMatch(l -> l.contains("\"board\":\"maybe\""));
        assertThat(before.stream().filter(l -> !now.contains(l)).toList()).hasSize(1).allMatch(l -> l.contains("\"board\":\"commander\""));
        snapshot.restore(files);

        // the first deck backups (18 Dec) had every card inside its deck's line; they still restore
        snapshot.restore(Map.of("decks.jsonl", """
                {"name":"Old","format":"commander","description":null,"createdAt":"2026-12-18T04:28:18Z","updatedAt":"2026-12-18T11:32:29Z","cards":[{"board":"main","scryfallId":"dddddddd-0000-0000-0000-000000000001","finish":"foil","quantity":2,"addedAt":"2026-12-18T04:28:19Z"}]}
                """));
        assertThat(snapshot.export().get("deck-cards.jsonl")).contains("\"finish\":\"foil\",\"quantity\":2");
        snapshot.restore(files);

        long restored = jdbc.sql("SELECT id FROM deck").query(Long.class).single();
        mvc.perform(delete("/api/decks/" + restored)).andExpect(status().isNoContent());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM deck_card").query(Integer.class).single()).isZero();
    }

    @Test
    @Order(23)
    void scryfallIdsPointingAtAWorldChampionshipCardAreIgnored() throws Exception {
        // Revised has three Forests (#304-306) and Cardmarket three listings (8001-8003). Scryfall carries the id of 8001
        // on #304, but gives #305 and #306 the ids of two gold-bordered World Championship 2002 Forests (8012, 8013).
        jdbc.sql("""
                INSERT INTO scryfall_card (id, oracle_id, cardmarket_id, name, set_code, set_name, collector_number, border_color,
                    image_normal, scryfall_uri) VALUES
                ('eeeeeeee-0000-0000-0000-000000000304', 'forest', 8001, 'Forest', '3ed', 'Revised Edition', '304', 'white',
                 'https://img.example/304.jpg', 'https://scryfall.example/304'),
                ('eeeeeeee-0000-0000-0000-000000000305', 'forest', 8012, 'Forest', '3ed', 'Revised Edition', '305', 'white',
                 'https://img.example/305.jpg', 'https://scryfall.example/305'),
                ('eeeeeeee-0000-0000-0000-000000000306', 'forest', 8013, 'Forest', '3ed', 'Revised Edition', '306', 'white',
                 'https://img.example/306.jpg', 'https://scryfall.example/306'),
                ('eeeeeeee-0000-0000-0000-000000000328', 'forest', 8011, 'Forest', 'wc02', 'World Championship Decks 2002',
                 'shh328', 'gold', 'https://img.example/shh328.jpg', 'https://scryfall.example/shh328'),
                ('eeeeeeee-0000-0000-0000-000000000253', 'elves', 8014, 'Llanowar Elves', 'wc02', 'World Championship Decks 2002',
                 'shh253', 'gold', 'https://img.example/shh253.jpg', 'https://scryfall.example/shh253'),
                ('eeeeeeee-0000-0000-0000-000000000231', 'birds', 8015, 'Birds of Paradise', 'wc02', 'World Championship Decks 2002',
                 'shh231', 'gold', 'https://img.example/shh231.jpg', 'https://scryfall.example/shh231')""").update();
        jdbc.sql("""
                INSERT INTO cm_product (id_product, name, id_expansion) VALUES
                    (8001, 'Forest', 92), (8002, 'Forest', 92), (8003, 'Forest', 92),
                    (8011, 'Forest', 93), (8012, 'Forest', 93), (8013, 'Forest', 93),
                    (8014, 'Llanowar Elves', 93), (8015, 'Birds of Paradise', 93)""").update();
        linker.rebuild();

        // Revised gets its own three Forests: 8001 by id, the other two take the printings left over, in order
        mvc.perform(get("/api/cards/8001")).andExpect(jsonPath("$.card.collectorNumber").value("304"));
        mvc.perform(get("/api/cards/8002"))
                .andExpect(jsonPath("$.card.linkMethod").value("FREED_PRINTING"))
                .andExpect(jsonPath("$.card.setCode").value("3ed"))
                .andExpect(jsonPath("$.card.collectorNumber").value("305"));
        mvc.perform(get("/api/cards/8003")).andExpect(jsonPath("$.card.collectorNumber").value("306"));
        // The World Championship Forests stay in their own set
        mvc.perform(get("/api/cards/8012"))
                .andExpect(jsonPath("$.card.setCode").value("wc02"))
                .andExpect(jsonPath("$.card.linkNote").value(containsString("Revised Edition #305")));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM product WHERE set_code = '3ed'").query(Integer.class).single()).isEqualTo(3);

        jdbc.sql("DELETE FROM cm_product WHERE id_product BETWEEN 8001 AND 8015").update();
        jdbc.sql("DELETE FROM scryfall_card WHERE set_code IN ('3ed', 'wc02')").update();
        linker.rebuild();
    }
}
