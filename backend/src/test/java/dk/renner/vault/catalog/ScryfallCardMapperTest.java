package dk.renner.vault.catalog;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class ScryfallCardMapperTest {
    private static final int IMAGE_NORMAL = 14, IMAGE_LARGE = 15, IMAGE_ART = 16, IMAGE_BACK = 17, MANA_COST = 9, TYPE_LINE = 10, ORACLE_TEXT = 11, CMC = 29, FLAVOR_NAME = 34, STATS = 35,
            IMAGE_JPEG = 36, IMAGE_BACK_JPEG = 37;
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void picturesUseScryfallsNewSizes() {
        // all twelve names were served side by side in December 2026
        Object[] now = ScryfallCardMapper.toRow(card("""
                {"id":"r","image_uris":{"normal":"n.jpg","large":"l.jpg","art_crop":"ac.jpg",
                 "grid":"g.webp","display":"d.webp","art":"a.webp","jpeg":"n.jpg"}}"""));
        assertThat(now[IMAGE_NORMAL]).isEqualTo("g.webp");
        assertThat(now[IMAGE_LARGE]).isEqualTo("d.webp");
        assertThat(now[IMAGE_ART]).isEqualTo("a.webp");
        assertThat(now[IMAGE_JPEG]).as("the scanner's picture").isEqualTo("n.jpg");
    }

    @Test
    void picturesFromAnOlderFileKeepTheirLinks() {
        Object[] old = ScryfallCardMapper.toRow(card("""
                {"id":"r","card_faces":[{"image_uris":{"normal":"n.jpg","large":"l.jpg","art_crop":"ac.jpg"}},
                                        {"image_uris":{"normal":"b.jpg"}}]}"""));
        assertThat(old[IMAGE_NORMAL]).isEqualTo("n.jpg");
        assertThat(old[IMAGE_LARGE]).isEqualTo("l.jpg");
        assertThat(old[IMAGE_ART]).isEqualTo("ac.jpg");
        assertThat(old[IMAGE_BACK]).isEqualTo("b.jpg");
        assertThat(old[IMAGE_JPEG]).isEqualTo("n.jpg");
        assertThat(old[IMAGE_BACK_JPEG]).isEqualTo("b.jpg");
    }

    /** Trimmed from Scryfall's ECL 348: a reversible card has types, text and mana value only on its faces. */
    @Test
    void reversibleCardTakesItsFieldsFromTheFrontFace() {
        Object[] row = ScryfallCardMapper.toRow(card("""
                {"id":"eb96c335-9ed3-4f7d-b07a-185ff4044976","name":"Steam Vents // Steam Vents","layout":"reversible_card",
                 "set":"ecl","collector_number":"348","color_identity":["R","U"],
                 "card_faces":[
                   {"oracle_id":"17039058","name":"Steam Vents","mana_cost":"","cmc":0.0,"type_line":"Land — Island Mountain",
                    "oracle_text":"({T}: Add {U} or {R}.)","colors":[]},
                   {"oracle_id":"17039058","name":"Steam Vents","mana_cost":"","cmc":0.0,"type_line":"Land — Island Mountain",
                    "oracle_text":"({T}: Add {U} or {R}.)","colors":[]}]}"""));

        assertThat(row[TYPE_LINE]).isEqualTo("Land — Island Mountain");
        assertThat(row[ORACLE_TEXT]).isEqualTo("({T}: Add {U} or {R}.)");
        assertThat(row[MANA_COST]).isEqualTo("");
        assertThat(row[CMC]).isEqualTo(0.0);
    }

    @Test
    void reversibleCardWithTwoDifferentCardsJoinsTheirTypes() {
        Object[] row = ScryfallCardMapper.toRow(card("""
                {"id":"x","name":"A // B","layout":"reversible_card",
                 "card_faces":[{"oracle_id":"a","name":"A","type_line":"Creature — Elf","oracle_text":"a","cmc":1.0},
                               {"oracle_id":"b","name":"B","type_line":"Instant","oracle_text":"b","cmc":2.0}]}"""));

        assertThat(row[TYPE_LINE]).isEqualTo("Creature — Elf // Instant");
        assertThat(row[ORACLE_TEXT]).isEqualTo("A: a\n—\nB: b");
        assertThat(row[CMC]).isEqualTo(1.0);
    }

    @Test
    void topLevelFieldsWinWhenScryfallGivesThem() {
        Object[] row = ScryfallCardMapper.toRow(card("""
                {"id":"y","name":"Front // Back","layout":"transform","type_line":"Creature — Human // Creature — Werewolf",
                 "cmc":2.0,"card_faces":[{"name":"Front","type_line":"Creature — Human","oracle_text":"f"},
                                         {"name":"Back","type_line":"Creature — Werewolf","oracle_text":"b"}]}"""));

        assertThat(row[TYPE_LINE]).isEqualTo("Creature — Human // Creature — Werewolf");
        assertThat(row[CMC]).isEqualTo(2.0);
    }

    /** Scryfall calls Pearl Collector (an Alchemy card, later an acorn one) legal in Duel Commander only. */
    @Test
    void duelCommanderLeavesOutCardsNoPaperFormatAllows() {
        assertThat(ScryfallCardMapper.legalities(card("""
                {"vintage":"not_legal","commander":"not_legal","duel":"legal","historic":"legal"}""")))
                .isEqualTo("{\"vintage\":\"not_legal\",\"commander\":\"not_legal\",\"duel\":\"not_legal\"}");
        // made for Commander, so not in Vintage: stays legal
        assertThat(ScryfallCardMapper.legalities(card("""
                {"vintage":"not_legal","commander":"legal","duel":"legal"}"""))).contains("\"duel\":\"legal\"");
        assertThat(ScryfallCardMapper.legalities(card("""
                {"vintage":"legal","commander":"legal","duel":"restricted"}"""))).contains("\"duel\":\"restricted\"");
    }

    @Test
    void flavorNameOfACrossoverPrinting() {
        Object[] row = ScryfallCardMapper.toRow(card("""
                {"id":"z","name":"Arcane Signet","flavor_name":"Earth's Mightiest Emblem","set":"sld","collector_number":"908"}"""));
        assertThat(row[FLAVOR_NAME]).isEqualTo("Earth's Mightiest Emblem");
        assertThat(row).hasSize(38);

        Object[] faces = ScryfallCardMapper.toRow(card("""
                {"id":"w","name":"A // B","card_faces":[{"name":"A","flavor_name":"X"},{"name":"B"}]}"""));
        assertThat(faces[FLAVOR_NAME]).isEqualTo("X");
        assertThat(ScryfallCardMapper.toRow(card("{\"id\":\"v\",\"name\":\"Plain\"}"))[FLAVOR_NAME]).isNull();
    }

    @Test
    void statsPerFace() {
        assertThat(stats("\"power\":\"*\",\"toughness\":\"1+*\"")).isEqualTo("*/1+*");
        assertThat(stats("\"loyalty\":\"6\"")).isEqualTo("6");
        assertThat(stats("\"type_line\":\"Instant\"")).isNull();
        assertThat(stats("\"card_faces\":[{\"power\":\"0\",\"toughness\":\"2\"},{\"loyalty\":\"5\"}]")).isEqualTo("0/2 // 5");
        assertThat(stats("\"card_faces\":[{\"defense\":\"3\"},{\"power\":\"4\",\"toughness\":\"4\"}]")).isEqualTo("3 // 4/4");
        assertThat(stats("\"card_faces\":[{\"name\":\"Land\"},{\"power\":\"9\",\"toughness\":\"7\"}]")).isEqualTo(" // 9/7");
        // Scryfall also gives an adventure's creature stats at the top
        assertThat(stats("\"power\":\"4\",\"toughness\":\"3\",\"card_faces\":[{\"power\":\"4\",\"toughness\":\"3\"},{}]")).isEqualTo("4/3 // ");
        assertThat(stats("""
                "layout":"reversible_card","card_faces":[{"oracle_id":"a","power":"2","toughness":"2"},
                {"oracle_id":"a","power":"2","toughness":"2"}]""")).isEqualTo("2/2");
    }

    private Object stats(String fields) {
        return ScryfallCardMapper.toRow(card("{\"id\":\"s\",\"name\":\"S\"," + fields + "}"))[STATS];
    }

    private JsonNode card(String text) {
        return json.readTree(text);
    }
}
