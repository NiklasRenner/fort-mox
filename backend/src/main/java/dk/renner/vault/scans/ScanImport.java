package dk.renner.vault.scans;

import dk.renner.vault.collection.CollectionRepository;
import dk.renner.vault.decks.DeckService;
import dk.renner.vault.decks.Printings;
import dk.renner.vault.scans.recognition.ReferenceCards;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The list of scanned cards waiting to go into the collection. The live scanner puts every frame it keeps on it
 * ({@link #enlist}); the user fixes card and finish, removes what shouldn't be there, and adds the rest. Cards the
 * collection already has (bought on Cardmarket, most likely) are flagged so the user decides: add again or skip.
 * <p>
 * The collection is kept per Cardmarket listing, so a scanned printing + finish is added as that printing's listing in
 * that finish. A printing Cardmarket doesn't sell can't be added (it says so).
 */
@Service
public class ScanImport {
    public static final String PENDING = "pending", ADDED = "added", SKIPPED = "skipped";

    private final JdbcClient jdbc;
    private final ScanRepository scans;
    private final CollectionRepository collection;
    private final DeckService decks;
    private final Printings printings;
    private final ReferenceCards references;

    public ScanImport(JdbcClient jdbc, ScanRepository scans, CollectionRepository collection, DeckService decks,
                      Printings printings, ReferenceCards references) {
        this.jdbc = jdbc;
        this.scans = scans;
        this.collection = collection;
        this.decks = decks;
        this.printings = printings;
        this.references = references;
    }

    /**
     * One scanned card on the list.
     *
     * @param finish    the finish it will be added in: the one picked, else normal (see ScanTags.defaultFinish)
     * @param idProduct the Cardmarket listing it would be added as; null when it can't be added yet
     * @param owned     copies of this printing in this finish already in the collection
     * @param problem   why it can't be added yet (no card, no finish, not sold on Cardmarket); null when it can
     * @param canBeCommander the card could lead a Commander deck (offered first when picking the commander)
     * @param anyNumber a basic land or the like: several copies scanned one after the other are expected, not a repeat
     * @param versions  the printings it could be when the scanner couldn't tell, the suggested one first; else empty
     */
    public record Entry(ScanRepository.Photo photo, String finish, Integer idProduct, boolean foil, int owned, String problem,
                        boolean canBeCommander, boolean anyNumber, List<ReferenceCards.Card> versions) {}

    public List<Entry> list() {
        var photos = scans.byImportState(PENDING);
        var ids = photos.stream().map(ScanRepository.Photo::printingId).filter(Objects::nonNull).distinct().toList();
        var cards = printings.byIds(ids);
        var versions = references.find(photos.stream().flatMap(p -> p.versionIds().stream()).distinct().toList());
        var out = new ArrayList<Entry>();
        for (var p : photos) out.add(entry(p, p.printingId() == null ? null : cards.get(p.printingId()),
                p.versionIds().stream().map(versions::get).filter(Objects::nonNull).toList()));
        return out;
    }

    Entry entry(ScanRepository.Photo p) {
        return entry(p, null, List.of());
    }

    private Entry entry(ScanRepository.Photo p, Printings.Printing card, List<ReferenceCards.Card> versions) {
        if (p.printingId() == null) return new Entry(p, null, null, false, 0, "Pick the card", false, false, versions);
        String finish = p.finish() != null ? p.finish() : ScanTags.defaultFinish(p.finishes());
        boolean foil = !"nonfoil".equals(finish);
        Integer product = listingFor(p.printingId(), finish);
        int owned = owned(p.printingId(), foil);
        return new Entry(p, finish, product, foil, owned, product == null ? "Not sold on Cardmarket, can't be added" : null,
                card != null && card.canBeCommander(), card != null && card.anyNumber(), versions);
    }

    /** The live scanner kept this frame: put it on the list (once; a photo sent twice isn't listed twice). */
    public void enlist(long photoId) {
        jdbc.sql("UPDATE scan_photo SET import_state = ? WHERE id = ? AND import_state IS NULL")
                .params(PENDING, photoId).update();
    }

    /** Take it off the list without adding it. The photo stays (test data). */
    public void skip(long photoId) {
        jdbc.sql("UPDATE scan_photo SET import_state = ? WHERE id = ? AND import_state = ?")
                .params(SKIPPED, photoId, PENDING).update();
    }

    /**
     * Also register the scans as a deck (scan a whole Commander deck in one go): an existing deck ({@code deckId}) or a
     * new one ({@code newName}). {@code commanders}: scans that go on the commander board; the rest go in the main deck.
     */
    public record DeckTarget(Long deckId, String newName, String format, Collection<Long> commanders) {}

    /** @param deckId the deck the scans went into, null when none was asked for */
    public record Outcome(int added, int skipped, List<Long> notAdded, Long deckId, int deckCards) {}

    /**
     * Adds the {@code add} scans to the collection, one copy each, and takes the {@code skip} ones off the list.
     * Scans that aren't pending, or can't be added (see {@link Entry#problem}), are left as they are and reported.
     * With a {@code deck}, every one of those scans that names a card goes into the deck, skipped ones too: a card you
     * already own and don't add again is still in the deck. {@code remove}: off the list like {@code skip}, but not
     * in the deck either (the scanner read the same card twice).
     */
    @Transactional
    public Outcome accept(Collection<Long> add, Collection<Long> skip, Collection<Long> remove, DeckTarget deck) {
        var both = new HashSet<>(add);
        both.retainAll(skip);
        if (!both.isEmpty()) throw new IllegalArgumentException("Both added and skipped: " + both);
        var removed = new HashSet<>(remove);
        removed.retainAll(concat(add, skip));
        if (!removed.isEmpty()) throw new IllegalArgumentException("Both removed and kept: " + removed);
        int added = 0, skipped = 0;
        var notAdded = new ArrayList<Long>();
        // read before anything changes state, for the deck
        var forDeck = new ArrayList<Entry>();
        if (deck != null) {
            for (long id : concat(add, skip)) {
                pending(id).filter(p -> p.printingId() != null).ifPresent(p -> forDeck.add(entry(p)));
            }
        }
        for (long id : add) {
            var e = pending(id).map(this::entry).orElse(null);
            if (e == null || e.problem() != null) {
                notAdded.add(id);
                continue;
            }
            long item = collection.insert(new CollectionRepository.NewItem(e.idProduct(), 1, e.foil(), null, null, null,
                    null, "Scanned"));
            jdbc.sql("UPDATE scan_photo SET import_state = ?, collection_item_id = ? WHERE id = ?")
                    .params(ADDED, item, id).update();
            added++;
        }
        for (long id : concat(skip, remove)) {
            skipped += jdbc.sql("UPDATE scan_photo SET import_state = ? WHERE id = ? AND import_state = ?")
                    .params(SKIPPED, id, PENDING).update();
        }
        Long deckId = deck == null ? null : addToDeck(deck, forDeck);
        return new Outcome(added, skipped, notAdded, deckId, forDeck.size());
    }

    private Optional<ScanRepository.Photo> pending(long photoId) {
        return scans.find(photoId).filter(p -> PENDING.equals(p.importState()));
    }

    /** Puts the scans in the deck, which is made first if it's a new one. Returns its id. */
    private long addToDeck(DeckTarget deck, List<Entry> cards) {
        long deckId = deck.deckId() != null ? deck.deckId()
                : decks.create(deck.newName(), deck.format() == null ? DeckService.DEFAULT_FORMAT : deck.format(), null);
        var commanders = deck.commanders() == null ? Set.<Long>of() : new HashSet<>(deck.commanders());
        for (var e : cards) {
            String board = commanders.contains(e.photo().id()) ? "commander" : "main";
            decks.addCard(deckId, new DeckService.NewCard(e.photo().printingId(), null, e.finish(), board, 1));
        }
        return deckId;
    }

    private static List<Long> concat(Collection<Long> a, Collection<Long> b) {
        var out = new ArrayList<Long>(a);
        out.addAll(b);
        return out;
    }

    /** The listing a printing in a finish is added as: the same choice the deck page prices it by (Printings.listings). */
    Integer listingFor(String printingId, String finish) {
        return printings.listings(List.of(new Printings.Key(printingId, finish))).get(new Printings.Key(printingId, finish));
    }

    /** Copies of a printing in the collection, foil or not, whichever listing they were added as. */
    int owned(String printingId, boolean foil) {
        return jdbc.sql("""
                SELECT COALESCE(SUM(o.quantity), 0) FROM owned_item o
                  JOIN product p ON p.id_product = o.id_product
                 WHERE (p.printing_id = :printing OR (p.printing_id IS NULL AND p.scryfall_id = :printing))
                   AND o.foil = :foil""")
                .param("printing", printingId).param("foil", foil ? 1 : 0).query(Integer.class).single();
    }
}
