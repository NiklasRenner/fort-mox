package dk.renner.vault.catalog;

import dk.renner.vault.AppTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** What s: and s= find, on sets whose codes and names run into each other. */
class SetSearchTest extends AppTest {
    @Autowired CatalogRepository catalog;
    @Autowired SearchIndex index;

    @BeforeEach
    void sets() {
        if (jdbc.sql("SELECT COUNT(*) FROM product").query(Integer.class).single() > 0) return;
        String[][] sets = {{"kld", "Kaladesh"}, {"mps", "Kaladesh Inventions"}, {"jmp", "Jumpstart"},
                {"pcmp", "Champs and States"}, {"inv", "Invasion"}, {"war", "War of the Spark"},
                {"bro", "The Brothers' War"}, {"khm", "Kaldheim"}, {null, "Kaldheim"}, {"pkhm", "Kaldheim Promos"},
                {null, "Legends (other printing)"}, {"ps13", "San Diego Comic-Con 2013"}, {null, null}};
        for (int i = 0; i < sets.length; i++) {
            jdbc.sql("INSERT INTO product (id_product, name, set_code, set_name, match_type, is_mtg) VALUES (?, ?, ?, ?, 'NONE', 1)")
                    .params(i + 1, "Card " + (char) ('A' + i), sets[i][0], sets[i][1]).update();
        }
        index.rebuild();
    }

    private List<String> found(String q) {
        return catalog.search(new SearchQuery(q, false, SearchQuery.Sort.NAME, 100, 0)).cards().stream()
                .map(CardSummary::setName).toList();
    }

    @Test
    void aSetCodeFindsOnlyThatSet() {
        assertThat(found("s:mps")).containsExactly("Kaladesh Inventions"); // not juMPStart or chaMPS
        assertThat(found("s:MPS")).containsExactly("Kaladesh Inventions");
        // also when another set's name has a word starting with the code
        assertThat(found("s:inv")).containsExactly("Invasion");
        assertThat(found("s:war")).containsExactly("War of the Spark");
        // with the set's listings that have its name but no code
        assertThat(found("s:khm")).containsExactly("Kaldheim", "Kaldheim");
    }

    @Test
    void otherTextFindsSetsByTheWordsOfTheirName() {
        assertThat(found("s:kaladesh")).containsExactly("Kaladesh", "Kaladesh Inventions");
        assertThat(found("s:invent")).containsExactly("Kaladesh Inventions");
        assertThat(found("s:\"kaladesh inv\"")).containsExactly("Kaladesh Inventions");
        assertThat(found("s:brothers")).containsExactly("The Brothers' War");
        assertThat(found("s:other")).containsExactly("Legends (other printing)");
        assertThat(found("s:con")).containsExactly("San Diego Comic-Con 2013");
        assertThat(found("s:comic-con")).containsExactly("San Diego Comic-Con 2013");
        assertThat(found("s:start")).isEmpty(); // the middle of a word
    }

    @Test
    void equalsIsTheWholeName() {
        assertThat(found("s=kaladesh")).containsExactly("Kaladesh");
        assertThat(found("s=kaldheim")).containsExactly("Kaldheim", "Kaldheim");
        assertThat(found("s=\"Legends (other printing)\"")).containsExactly("Legends (other printing)");
        assertThat(found("s=mps")).containsExactly("Kaladesh Inventions");
        assertThat(found("s=kalad")).isEmpty();
    }

    @Test
    void notASetKeepsCardsWithoutOne() {
        assertThat(found("!s:kaladesh")).hasSize(11).containsNull();
        assertThat(found("!s:mps")).hasSize(12).contains("Kaladesh").containsNull();
    }
}
