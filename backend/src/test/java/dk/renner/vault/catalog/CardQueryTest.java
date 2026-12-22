package dk.renner.vault.catalog;

import dk.renner.vault.catalog.CardQuery.Field;
import dk.renner.vault.catalog.CardQuery.Op;
import dk.renner.vault.catalog.CardQuery.Term;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CardQueryTest {

    static List<Term> terms(String q) {
        return CardQuery.parse(q).terms();
    }

    @Test
    void bareWordsAreNameTerms() {
        assertThat(terms("Lightning  Bolt")).containsExactly(
                new Term(Field.NAME, Op.CONTAINS, "lightning", false),
                new Term(Field.NAME, Op.CONTAINS, "bolt", false));
        assertThat(terms("\"lightning bolt\"")).containsExactly(new Term(Field.NAME, Op.CONTAINS, "lightning bolt", false));
        assertThat(terms("  ")).isEmpty();
    }

    @Test
    void requiredNameIsTheNameWordsThatMustMatch() {
        assertThat(CardQuery.parse("lightning t:instant bolt").requiredName()).isEqualTo("lightning bolt");
        // words under an or or a negation don't have to be in the name
        assertThat(CardQuery.parse("bolt or shock").requiredName()).isEmpty();
        assertThat(CardQuery.parse("bolt !shock").requiredName()).isEqualTo("bolt");
        assertThat(CardQuery.parse("t:goblin").requiredName()).isEmpty();
    }

    @Test
    void colonInsideANameIsJustText() {
        assertThat(terms("Protection: red")).containsExactly(
                new Term(Field.NAME, Op.CONTAINS, "protection:", false),
                new Term(Field.NAME, Op.CONTAINS, "red", false));
    }

    @Test
    void prefixes() {
        assertThat(terms("t:\"legendary creature\" d:draw s:MH3 n:bolt")).containsExactly(
                new Term(Field.TYPE, Op.CONTAINS, "legendary creature", false),
                new Term(Field.TEXT, Op.CONTAINS, "draw", false),
                new Term(Field.SET, Op.CONTAINS, "mh3", false),
                new Term(Field.NAME, Op.CONTAINS, "bolt", false));
        assertThat(terms("T:goblin")).containsExactly(new Term(Field.TYPE, Op.CONTAINS, "goblin", false));
    }

    @Test
    void setByCodeOrWordsAndExactly() {
        assertThat(terms("s:Kaladesh s=\"Born of the Gods\"")).containsExactly(
                new Term(Field.SET, Op.CONTAINS, "kaladesh", false),
                new Term(Field.SET, Op.EQ, "born of the gods", false));
        assertThatThrownBy(() -> terms("s>mh3")).hasMessageContaining("isn't supported");
    }

    @Test
    void rarityAcceptsLettersAndWords() {
        assertThat(terms("r:m r:Rare")).containsExactly(
                new Term(Field.RARITY, Op.EQ, "mythic", false), new Term(Field.RARITY, Op.EQ, "rare", false));
        assertThatThrownBy(() -> CardQuery.parse("r:x")).hasMessageContaining("Unknown rarity");
    }

    @Test
    void manaValueComparisons() {
        assertThat(terms("m:3 m<=2 m>5 m!=1 m=0.5")).containsExactly(
                new Term(Field.MANA_VALUE, Op.EQ, "3", false),
                new Term(Field.MANA_VALUE, Op.LE, "2", false),
                new Term(Field.MANA_VALUE, Op.GT, "5", false),
                new Term(Field.MANA_VALUE, Op.NE, "1", false),
                new Term(Field.MANA_VALUE, Op.EQ, "0.5", false));
        assertThatThrownBy(() -> CardQuery.parse("m:x")).hasMessageContaining("must be a number");
    }

    @Test
    void rangesWithOpenEnds() {
        assertThat(terms("m:2-4 m:-2 m:5- p:0-10 p:-1 p:2,5- y:2020 y:2010-2015 y:-2002")).containsExactly(
                new Term(Field.MANA_VALUE, Op.BETWEEN, "2..4", false),
                new Term(Field.MANA_VALUE, Op.BETWEEN, "..2", false),
                new Term(Field.MANA_VALUE, Op.BETWEEN, "5..", false),
                new Term(Field.PRICE, Op.BETWEEN, "0..10", false),
                new Term(Field.PRICE, Op.BETWEEN, "..1", false),
                new Term(Field.PRICE, Op.BETWEEN, "2.5..", false),
                new Term(Field.YEAR, Op.BETWEEN, "2020..2020", false),
                new Term(Field.YEAR, Op.BETWEEN, "2010..2015", false),
                new Term(Field.YEAR, Op.BETWEEN, "..2002", false));
        assertThat(terms("p<0.5 y>=2020")).containsExactly(
                new Term(Field.PRICE, Op.LT, "0.5", false), new Term(Field.YEAR, Op.GE, "2020", false));
        assertThatThrownBy(() -> CardQuery.parse("p:5")).hasMessageContaining("Price is a range");
        assertThatThrownBy(() -> CardQuery.parse("m:-")).hasMessageContaining("at least one end");
        assertThatThrownBy(() -> CardQuery.parse("y:20x")).hasMessageContaining("Year must be");
    }

    @Test
    void owned() {
        assertThat(terms("is:owned !is:owned own:2 own>=1")).containsExactly(
                new Term(Field.OWNED, Op.EQ, "y", false), new Term(Field.OWNED, Op.EQ, "y", true),
                new Term(Field.COPIES, Op.EQ, "2", false), new Term(Field.COPIES, Op.GE, "1", false));
        // old links: o:y / o:n / o:a still mean owned; any other o: is rules text, as on Scryfall
        assertThat(terms("o:y o:n o:a")).containsExactly(
                new Term(Field.OWNED, Op.EQ, "y", false), new Term(Field.OWNED, Op.EQ, "n", false));
        assertThat(terms("o:draw oracle:flying o:\"y\"")).containsExactly(
                new Term(Field.TEXT, Op.CONTAINS, "draw", false), new Term(Field.TEXT, Op.CONTAINS, "flying", false),
                new Term(Field.TEXT, Op.CONTAINS, "y", false));
        assertThatThrownBy(() -> CardQuery.parse("own:1.5")).hasMessageContaining("whole number");
    }

    @Test
    void rangeSqlScalesEuroToCents() {
        var params = new HashMap<String, Object>();
        assertThat(CatalogRepository.termsSql(CardQuery.parse("p:-1.5"), params)).isEqualTo(" AND (cp.price <= :t0_hi)");
        assertThat(params).containsEntry("t0_hi", 150.0).doesNotContainKey("t0");
    }

    @Test
    void colorsAreCanonicalWubrg() {
        assertThat(terms("c:gr c=UW c<=rg c:c c:m c:red")).containsExactly(
                new Term(Field.COLOR, Op.GE, "RG", false),
                new Term(Field.COLOR, Op.EQ, "WU", false),
                new Term(Field.COLOR, Op.LE, "RG", false),
                new Term(Field.COLOR, Op.GE, "", false),
                new Term(Field.COLOR, Op.GE, "M", false),
                new Term(Field.COLOR, Op.GE, "R", false));
        assertThatThrownBy(() -> CardQuery.parse("c:rx")).hasMessageContaining("Unknown colour");
        assertThatThrownBy(() -> CardQuery.parse("c<r")).hasMessageContaining("isn't supported");
    }

    @Test
    void bangNegates() {
        assertThat(terms("!t:creature !bolt")).containsExactly(
                new Term(Field.TYPE, Op.CONTAINS, "creature", true),
                new Term(Field.NAME, Op.CONTAINS, "bolt", true));
        assertThat(terms("!")).isEmpty();
        // a minus is just text (it's used in ranges like p:-1), and != is still "not equal"
        assertThat(terms("-bolt m!=1")).containsExactly(
                name("-bolt"), new Term(Field.MANA_VALUE, Op.NE, "1", false));
        assertThat(terms("Ach! Hans")).containsExactly(name("ach!"), name("hans"));
    }

    @Test
    void unknownOrEmptyFiltersAreErrors() {
        assertThatThrownBy(() -> CardQuery.parse("x:draw")).hasMessageContaining("Unknown filter \"x:\"");
        assertThatThrownBy(() -> CardQuery.parse("t:\"\"")).hasMessageContaining("needs a value");
    }

    static Term name(String v) {
        return new Term(Field.NAME, Op.CONTAINS, v, false);
    }

    static Term type(String v) {
        return new Term(Field.TYPE, Op.CONTAINS, v, false);
    }

    @Test
    void orAndParentheses() {
        assertThat(CardQuery.parse("t:goblin OR t:elf").root()).isEqualTo(new CardQuery.Any(List.of(type("goblin"), type("elf"))));
        // "and" binds tighter than "or"; side by side means and
        assertThat(CardQuery.parse("a b or c").root()).isEqualTo(
                new CardQuery.Any(List.of(new CardQuery.All(List.of(name("a"), name("b"))), name("c"))));
        assertThat(CardQuery.parse("a and b").root()).isEqualTo(new CardQuery.All(List.of(name("a"), name("b"))));
        assertThat(CardQuery.parse("a&b").root()).isEqualTo(new CardQuery.All(List.of(name("a"), name("b"))));
        assertThat(CardQuery.parse("a|b").root()).isEqualTo(new CardQuery.Any(List.of(name("a"), name("b"))));
        assertThat(CardQuery.parse("c:r (t:goblin or t:dragon)").root()).isEqualTo(new CardQuery.All(List.of(
                new Term(Field.COLOR, Op.GE, "R", false), new CardQuery.Any(List.of(type("goblin"), type("dragon"))))));
        assertThat(CardQuery.parse("!(t:goblin | t:elf)").root())
                .isEqualTo(new CardQuery.Not(new CardQuery.Any(List.of(type("goblin"), type("elf")))));
        assertThat(CardQuery.parse("\"fight or flight\"").root()).isEqualTo(name("fight or flight"));
        assertThat(CardQuery.parse("((bolt))").root()).isEqualTo(name("bolt"));
    }

    @Test
    void halfTypedQueriesStillParse() {
        assertThat(CardQuery.parse("t:goblin or").root()).isEqualTo(type("goblin"));
        assertThat(CardQuery.parse("(t:goblin or t:elf").root()).isEqualTo(new CardQuery.Any(List.of(type("goblin"), type("elf"))));
        assertThat(CardQuery.parse("t:goblin) t:elf").root()).isEqualTo(new CardQuery.All(List.of(type("goblin"), type("elf"))));
        assertThat(CardQuery.parse("()").isEmpty()).isTrue();
        assertThat(CardQuery.parse("o:a").isEmpty()).isTrue();
    }

    @Test
    void booleanSql() {
        var params = new HashMap<String, Object>();
        assertThat(CatalogRepository.termsSql(CardQuery.parse("bolt & !(t:a|t:b)"), params)).isEqualTo(
                " AND (((p.name LIKE '%' || :t0 || '%' OR p.flavor_name LIKE '%' || :t0 || '%')) AND NOT COALESCE((((p.type_line LIKE '%' || :t1 || '%')"
                + " OR (p.type_line LIKE '%' || :t2 || '%'))), 0))");
        assertThat(params).containsEntry("t0", "bolt").containsEntry("t2", "b");
    }

    @Test
    void identityMeansFitsInTheseColours() {
        assertThat(terms("i:buw id=wu identity>=b i:c")).containsExactly(
                new Term(Field.IDENTITY, Op.LE, "WUB", false),
                new Term(Field.IDENTITY, Op.EQ, "WU", false),
                new Term(Field.IDENTITY, Op.GE, "B", false),
                new Term(Field.IDENTITY, Op.LE, "", false));
        assertThatThrownBy(() -> CardQuery.parse("i:m")).hasMessageContaining("isn't supported");
        var params = new HashMap<String, Object>();
        // colourless cards (identity '') fit every deck
        assertThat(CatalogRepository.termsSql(CardQuery.parse("i:wub"), params)).isEqualTo(
                " AND (instr(p.color_identity, 'R') = 0 AND instr(p.color_identity, 'G') = 0 AND p.color_identity IS NOT NULL)");
    }

    @Test
    void colourSql() {
        var params = new HashMap<String, Object>();
        assertThat(CatalogRepository.termsSql(CardQuery.parse("c<=rg"), params))
                .isEqualTo(" AND (instr(p.colors, 'W') = 0 AND instr(p.colors, 'U') = 0 AND instr(p.colors, 'B') = 0"
                           + " AND p.colors IS NOT NULL)");
        assertThat(CatalogRepository.termsSql(CardQuery.parse("!c:r"), params))
                .isEqualTo(" AND NOT COALESCE((instr(p.colors, 'R') > 0), 0)");
    }

    @Test
    void functionTags() {
        assertThat(terms("otag:Removal tag:\"card advantage\" otag:mana_rock !function:burn")).containsExactly(
                new Term(Field.FUNCTION, Op.EQ, "removal", false),
                new Term(Field.FUNCTION, Op.EQ, "card-advantage", false),
                new Term(Field.FUNCTION, Op.EQ, "mana-rock", false),
                new Term(Field.FUNCTION, Op.EQ, "burn", true));
        assertThatThrownBy(() -> terms("otag<removal")).hasMessageContaining("isn't supported");
        // f: is format, as on Scryfall; a function label there points to otag:
        assertThatThrownBy(() -> terms("f:removal")).hasMessageContaining("otag:removal");
        var params = new HashMap<String, Object>();
        assertThat(CatalogRepository.termsSql(CardQuery.parse("otag:ramp"), params))
                .isEqualTo(" AND (p.oracle_id IN (SELECT oracle_id FROM card_tag WHERE tag = :t0))");
        assertThat(params).containsEntry("t0", "ramp");
    }

    @Test
    void formatsAndGameChangers() {
        assertThat(terms("f:pauper mv:2 cmc:3")).containsExactly(
                new Term(Field.LEGAL, Op.EQ, "pauper", false),
                new Term(Field.MANA_VALUE, Op.EQ, "2", false), new Term(Field.MANA_VALUE, Op.EQ, "3", false));
        assertThat(terms("legal:Modern l:edh banned:legacy restricted:vintage is:gc !is:game-changer")).containsExactly(
                new Term(Field.LEGAL, Op.EQ, "modern", false),
                new Term(Field.LEGAL, Op.EQ, "commander", false),
                new Term(Field.BANNED, Op.EQ, "legacy", false),
                new Term(Field.RESTRICTED, Op.EQ, "vintage", false),
                new Term(Field.GAME_CHANGER, Op.EQ, "y", false),
                new Term(Field.GAME_CHANGER, Op.EQ, "y", true));
        assertThat(terms("f:duel l:DC restricted:\"duel commander\"")).containsExactly(
                new Term(Field.LEGAL, Op.EQ, "duel", false),
                new Term(Field.LEGAL, Op.EQ, "duel", false),
                new Term(Field.RESTRICTED, Op.EQ, "duel", false));
        assertThatThrownBy(() -> terms("l:historic")).hasMessageContaining("Unknown format");
        assertThatThrownBy(() -> terms("is:foil")).hasMessageContaining("is:gamechanger");
        assertThat(CatalogRepository.termsSql(CardQuery.parse("l:vintage"), new HashMap<>()))
                .isEqualTo(" AND (json_extract(p.legalities, '$.vintage') IN ('legal', 'restricted'))");
    }

    @Test
    void deckAndOwnedCard() {
        assertThat(terms("deck:Kefka !is:ownedcard")).containsExactly(
                new Term(Field.DECK, Op.EQ, "kefka", false),
                new Term(Field.OWNED_CARD, Op.EQ, "y", true));
        assertThat(terms("deck:\"Edgar Markov\"")).containsExactly(new Term(Field.DECK, Op.EQ, "edgar markov", false));
        assertThat(CardQuery.parse("deck:4 t:creature (deck:a | deck:b) !deck:c").requiredDecks()).containsExactly("4");
        assertThatThrownBy(() -> CardQuery.parse("deck>3")).isInstanceOf(IllegalArgumentException.class);
    }
}
