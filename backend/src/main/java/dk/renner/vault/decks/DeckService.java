package dk.renner.vault.decks;

import dk.renner.vault.catalog.CardQuery;
import dk.renner.vault.catalog.CardSummary;
import dk.renner.vault.catalog.CatalogRepository;
import dk.renner.vault.decks.DeckText.Board;
import dk.renner.vault.prices.Valuation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Read model and edits for decks: each card with its Scryfall data, today's value and how many you own. */
@Service
public class DeckService {
    public static final String DEFAULT_FORMAT = "commander";
    /** Cards a Commander deck has, commander(s) included. */
    public static final int COMMANDER_DECK_SIZE = 100;

    private final DeckRepository decks;
    private final Printings printings;
    private final CatalogRepository catalog;

    public DeckService(DeckRepository decks, Printings printings, CatalogRepository catalog) {
        this.decks = decks;
        this.printings = printings;
        this.catalog = catalog;
    }

    /**
     * One deck row.
     *
     * @param idProduct      the Cardmarket listing that prices this printing in this finish (link to the card page);
     *                       null when Cardmarket doesn't sell it
     * @param unitValueCents today's value of one copy (prices.Valuation), null if unknown
     * @param owned          copies of this card in your collection, any printing
     * @param ownedPrinting  copies of this very printing, any finish
     * @param legal          false when the card isn't legal in the deck's format; null when we don't know
     * @param bannedAsCommander it is this deck's commander, and the format allows it only in the deck (Duel Commander)
     * @param outsideIdentity in a Commander or Duel Commander deck: has a colour the commander(s) don't
     * @param tooMany        in a singleton format: more than one copy of a card that isn't allowed to have more
     */
    public record DeckCard(long id, String board, int quantity, String finish, String scryfallId, String oracleId,
                           String name, String setCode, String setName, String collectorNumber, String manaCost,
                           String typeLine, Double cmc, String colorIdentity, List<String> finishes, String imageNormal,
                           String imageArtCrop, String imageBack, String artist, boolean gameChanger, boolean canBeCommander, Integer idProduct,
                           Long unitValueCents, int owned, int ownedPrinting, Boolean legal, boolean bannedAsCommander,
                           boolean outsideIdentity, boolean tooMany) {}

    /**
     * @param cards            cards in the deck (commander + main), not the maybeboard
     * @param valueCents       today's value of those cards
     * @param ownedCards       how many of them your collection covers (any printing)
     * @param missingValueCents value of the copies you don't own yet: what completing it would cost
     * @param colorIdentity    the commanders' colour identity (WUBRG), null without a commander
     * @param commanderArt     the deck's picture in the deck list (Scryfall art crop): the first commander's art, or the
     *                         first card's when there is no commander (formats without one, or none picked yet)
     */
    public record Summary(int cards, int maybe, long valueCents, int ownedCards, long missingValueCents,
                          String colorIdentity, int gameChangers, String commanderArt,
                          String commanderArtist, List<String> commanders) {}

    public record DeckView(DeckRepository.Deck deck, Summary summary, List<DeckCard> cards) {}

    public List<DeckView> all() {
        return decks.all().stream().map(this::view).toList();
    }

    public Optional<DeckView> find(long id) {
        return decks.find(id).map(this::view);
    }

    DeckView view(DeckRepository.Deck deck) {
        List<DeckRepository.Card> rows = decks.cards(deck.id());
        Map<String, Printings.Printing> info = printings.byIds(rows.stream().map(DeckRepository.Card::scryfallId).collect(Collectors.toSet()));
        Map<Printings.Key, Integer> listings = printings.listings(rows.stream()
                .map(r -> new Printings.Key(r.scryfallId(), r.finish())).collect(Collectors.toSet()));
        Map<Integer, CardSummary> prices = catalog.summaries(new HashSet<>(listings.values())).stream()
                .collect(Collectors.toMap(CardSummary::idProduct, Function.identity()));
        Printings.Owned owned = printings.owned(info.values().stream().map(Printings.Printing::oracleId)
                .filter(Objects::nonNull).collect(Collectors.toSet()));

        boolean commanderFormat = CardQuery.COMMANDER_FORMATS.contains(deck.format());
        String deckIdentity = commanderIdentity(rows, info);
        Map<String, Integer> playedCopies = playedCopies(rows, info);

        List<DeckCard> cards = new ArrayList<>();
        for (var r : rows) {
            var p = info.get(r.scryfallId());
            Integer listing = listings.get(new Printings.Key(r.scryfallId(), r.finish()));
            CardSummary price = listing == null ? null : prices.get(listing);
            Long unit = price == null ? null : Valuation.copyValue(price.value(), price.valueFoil(), !"nonfoil".equals(r.finish()));
            if (p == null) {
                cards.add(new DeckCard(r.id(), r.board(), r.quantity(), r.finish(), r.scryfallId(), null,
                        price != null ? price.name() : "Unknown card (Scryfall data not downloaded?)", null, null, null,
                        null, null, null, null, List.of(), null, null, null, null, false, false, listing, unit, 0, 0, null, false, false, false));
                continue;
            }
            boolean outside = commanderFormat && deckIdentity != null && p.colorIdentity() != null
                    && !p.colorIdentity().chars().allMatch(c -> deckIdentity.indexOf(c) >= 0);
            boolean tooMany = commanderFormat && !p.anyNumber() && !Board.MAYBE.key().equals(r.board())
                    && playedCopies.getOrDefault(p.oracleId(), 0) > 1;
            String standing = standing(p, deck.format());
            boolean bannedAsCommander = CardQuery.DUEL_COMMANDER.equals(deck.format()) && "restricted".equals(standing)
                    && Board.COMMANDER.key().equals(r.board());
            cards.add(new DeckCard(r.id(), r.board(), r.quantity(), r.finish(), r.scryfallId(), p.oracleId(), p.name(),
                    p.setCode(), p.setName(), p.collectorNumber(), p.manaCost(), p.typeLine(), p.cmc(), p.colorIdentity(),
                    p.finishList(), p.imageNormal(), p.imageArtCrop(), p.imageBack(), p.artist(), p.gameChanger(), p.canBeCommander(), listing, unit,
                    owned.card(p.oracleId()), owned.printing(p.id()), legal(standing), bannedAsCommander,
                    outside, tooMany));
        }
        cards.sort(Comparator.comparing((DeckCard c) -> Board.of(c.board()).ordinal())
                .thenComparing(c -> c.name().toLowerCase(Locale.ROOT)));
        return new DeckView(deck, summary(cards, deckIdentity), cards);
    }

    /** The commanders' colours together (letters may repeat), null without a commander we know. */
    private static String commanderIdentity(List<DeckRepository.Card> rows, Map<String, Printings.Printing> info) {
        String identity = null;
        for (var r : rows) {
            var p = info.get(r.scryfallId());
            if (Board.COMMANDER.key().equals(r.board()) && p != null && p.colorIdentity() != null) {
                identity = (identity == null ? "" : identity) + p.colorIdentity();
            }
        }
        return identity;
    }

    /** Copies per card (oracle id) on the commander and main boards together, for the singleton check. */
    private static Map<String, Integer> playedCopies(List<DeckRepository.Card> rows, Map<String, Printings.Printing> info) {
        Map<String, Integer> copies = new HashMap<>();
        for (var r : rows) {
            var p = info.get(r.scryfallId());
            if (!Board.MAYBE.key().equals(r.board()) && p != null && p.oracleId() != null) {
                copies.merge(p.oracleId(), r.quantity(), Integer::sum);
            }
        }
        return copies;
    }

    /** Scryfall's word for the card in that format (legal, not_legal, restricted, banned); null when we don't know. */
    private static String standing(Printings.Printing p, String format) {
        if (p.legalities() == null || format == null || !CardQuery.FORMATS.contains(format)) return null;
        var m = Pattern.compile("\"" + format + "\":\"([a-z_]+)\"").matcher(p.legalities());
        return m.find() ? m.group(1) : null;
    }

    private static Boolean legal(String standing) {
        return standing == null ? null : standing.equals("legal") || standing.equals("restricted");
    }

    private static Summary summary(List<DeckCard> cards, String identity) {
        int count = 0, maybe = 0, gameChangers = 0;
        long value = 0, missingValue = 0;
        DeckCard commander = null, first = null; // the first of each that has a picture
        List<String> commanders = new ArrayList<>();
        // what the collection still has for each card, handed out to the deck's rows in order
        Map<String, Integer> left = new HashMap<>();
        int ownedCards = 0;
        for (DeckCard c : cards) {
            if (Board.MAYBE.key().equals(c.board())) {
                maybe += c.quantity();
                continue;
            }
            count += c.quantity();
            String art = art(c);
            if (first == null && art != null) first = c;
            if (c.unitValueCents() != null) value += c.unitValueCents() * c.quantity();
            if (c.gameChanger()) gameChangers++;
            if (Board.COMMANDER.key().equals(c.board())) {
                commanders.add(c.name());
                if (commander == null && art != null) commander = c;
            }
            int have = c.oracleId() == null ? 0 : left.computeIfAbsent(c.oracleId(), k -> c.owned());
            int covered = Math.min(have, c.quantity());
            if (c.oracleId() != null) left.put(c.oracleId(), have - covered);
            ownedCards += covered;
            if (c.unitValueCents() != null) missingValue += c.unitValueCents() * (c.quantity() - covered);
        }
        String wubrg = identity == null ? null : "WUBRG".chars().filter(ch -> identity.indexOf(ch) >= 0)
                .mapToObj(ch -> String.valueOf((char) ch)).collect(Collectors.joining());
        DeckCard face = commander != null ? commander : first;
        return new Summary(count, maybe, value, ownedCards, missingValue, wubrg, gameChangers,
                face == null ? null : art(face), face == null ? null : face.artist(), commanders);
    }

    private static String art(DeckCard c) {
        return c.imageArtCrop() != null ? c.imageArtCrop() : c.imageNormal();
    }

    // ----- edits -----

    public long create(String name, String format, String description) {
        return decks.create(cleanName(name), cleanFormat(format), description);
    }

    public boolean update(long id, String name, String format, String description) {
        return decks.update(id, cleanName(name), cleanFormat(format), description) > 0;
    }

    public boolean delete(long id) {
        return decks.delete(id) > 0;
    }

    /** Where a card comes from when you add it: a Scryfall printing, or a Cardmarket listing (search results). */
    public record NewCard(String scryfallId, Integer idProduct, String finish, String board, Integer quantity) {}

    /**
     * Adds copies of a printing. Without a finish: the listing's own (Cardmarket split by finish), else the printing's
     * first (non-foil when it has one).
     */
    @Transactional
    public long addCard(long deckId, NewCard c) {
        requireDeck(deckId);
        String printingId = c.scryfallId();
        String finish = c.finish();
        if (printingId == null && c.idProduct() != null) {
            var l = printings.printingOfListing(c.idProduct())
                    .orElseThrow(() -> new IllegalArgumentException("That card isn't tied to a Scryfall printing, so it can't go in a deck"));
            printingId = l.printingId();
            if (finish == null) finish = l.finish();
        }
        if (printingId == null) throw new IllegalArgumentException("Say which card: scryfallId or idProduct");
        var p = printings.byIds(List.of(printingId)).get(printingId);
        if (p == null) throw new IllegalArgumentException("Unknown printing " + printingId);
        if (finish == null) finish = p.finishList().isEmpty() ? "nonfoil" : p.finishList().getFirst();
        long id = decks.add(deckId, board(c.board()).key(), printingId, cleanFinish(finish), c.quantity() == null ? 1 : Math.max(1, c.quantity()));
        decks.touch(deckId);
        return id;
    }

    /** A change to one deck row; null fields stay as they are. Quantity 0 removes it. */
    public record CardChange(Integer quantity, String board, String scryfallId, String finish) {}

    /**
     * Changes quantity, board, printing or finish. Moving onto a row that already has that printing + finish on that
     * board merges the two.
     */
    @Transactional
    public void changeCard(long deckId, long cardId, CardChange ch) {
        var card = decks.card(deckId, cardId).orElseThrow(() -> new NoSuchElementException("No such card in this deck"));
        int qty = ch.quantity() == null ? card.quantity() : ch.quantity();
        if (qty <= 0) {
            decks.deleteCard(deckId, cardId);
        } else {
            String board = ch.board() == null ? card.board() : board(ch.board()).key();
            String printing = ch.scryfallId() == null ? card.scryfallId() : ch.scryfallId();
            String finish = ch.finish() == null ? card.finish() : cleanFinish(ch.finish());
            if (!printing.equals(card.scryfallId()) && printings.byIds(List.of(printing)).isEmpty()) {
                throw new IllegalArgumentException("Unknown printing " + printing);
            }
            if (board.equals(card.board()) && printing.equals(card.scryfallId()) && finish.equals(card.finish())) {
                decks.setQuantity(cardId, qty);
            } else {
                decks.deleteCard(deckId, cardId);
                decks.add(deckId, board, printing, finish, qty);
            }
        }
        decks.touch(deckId);
    }

    public void removeCard(long deckId, long cardId) {
        if (decks.deleteCard(deckId, cardId) == 0) throw new NoSuchElementException("No such card in this deck");
        decks.touch(deckId);
    }

    /** The deck as Moxfield text (DeckText.format). */
    public String export(long deckId) {
        var view = find(deckId).orElseThrow(() -> new NoSuchElementException("No such deck"));
        return DeckText.format(view.cards().stream()
                .map(c -> new DeckText.Entry(Board.of(c.board()), c.quantity(), c.name(), c.setCode(), c.collectorNumber(), c.finish()))
                .toList());
    }

    public List<Printings.Printing> printingsOf(String oracleId) {
        return printings.printingsOf(oracleId);
    }

    void requireDeck(long deckId) {
        if (decks.find(deckId).isEmpty()) throw new NoSuchElementException("No such deck");
    }

    static Board board(String key) {
        if (key == null || key.isBlank()) return Board.MAIN;
        try {
            return Board.of(key);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown board " + key + " (commander, main or maybe)");
        }
    }

    static String cleanFinish(String finish) {
        if (finish == null) return "nonfoil";
        return switch (finish) {
            case "nonfoil", "foil", "etched" -> finish;
            default -> throw new IllegalArgumentException("Unknown finish " + finish + " (nonfoil, foil or etched)");
        };
    }

    static String cleanName(String name) {
        return name == null || name.isBlank() ? "Untitled deck" : name.strip();
    }

    static String cleanFormat(String format) {
        if (format == null || format.isBlank()) return DEFAULT_FORMAT;
        String f = CardQuery.formatKey(format);
        if (!CardQuery.FORMATS.contains(f)) throw new IllegalArgumentException("Unknown format " + format);
        return f;
    }
}
