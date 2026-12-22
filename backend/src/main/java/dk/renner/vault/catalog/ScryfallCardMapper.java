package dk.renner.vault.catalog;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;

/** Maps one Scryfall card JSON object to the columns of scryfall_card. Pure: easy to test. */
final class ScryfallCardMapper {
    private ScryfallCardMapper() {}

    static final String INSERT_SQL = """
            INSERT OR REPLACE INTO scryfall_card (id, oracle_id, cardmarket_id, name, set_code, set_name, collector_number,
                rarity, released_at, mana_cost, type_line, oracle_text, flavor_text, artist, image_normal, image_large,
                image_art_crop, image_back, finishes, frame_effects, promo, full_art, scryfall_uri, cardmarket_uri,
                layout, digital, border_color, promo_types, card_back_id, cmc, colors, game_changer, legalities,
                color_identity, flavor_name, stats, image_jpeg, image_back_jpeg)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""";

    /**
     * The first columns of a row are the ones card linking reads; the rest (search fields) come after. Only these
     * go into ScryfallSync's content hash, so a new search field doesn't trigger a full re-link.
     */
    static final int LINK_COLUMNS = 29;

    /**
     * Scryfall's names for a picture, best first. It replaced its JPEGs with WebP in the same sizes (grid, display, art)
     * and drops the old ones (large, art_crop; normal becomes jpeg) after 1 January 2027. The old names stay here for a
     * bulk file from before that.
     */
    private static final List<String> CARD = List.of("grid", "jpeg", "normal"),
            LARGE = List.of("display", "large"), ART = List.of("art", "art_crop");
    /** The scanner stays on JPEG, which Scryfall keeps: its index was built from these, and WebP matches a little worse. */
    private static final List<String> SCANNER = List.of("jpeg", "normal");

    static Object[] toRow(JsonNode c) {
        JsonNode faces = c.path("card_faces");
        JsonNode front = faces.isArray() && !faces.isEmpty() ? faces.get(0) : c;
        JsonNode images = c.has("image_uris") ? c.path("image_uris") : front.path("image_uris");
        JsonNode backImages = faces.isArray() && faces.size() > 1 ? faces.get(1).path("image_uris") : null;

        // Reversible cards (the same card printed on both sides, e.g. Secret Lair or ECL borderless lands) have no
        // top-level type line, rules text or mana value: only their faces do.
        boolean sameOnBothSides = "reversible_card".equals(text(c, "layout")) && faces.isArray() && faces.size() > 1
                && Objects.equals(text(faces.get(0), "oracle_id"), text(faces.get(1), "oracle_id"));
        String oracleText = text(c, "oracle_text");
        if (oracleText == null && sameOnBothSides) oracleText = text(front, "oracle_text");
        if (oracleText == null && faces.isArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonNode f : faces) {
                if (!sb.isEmpty()) sb.append("\n—\n");
                sb.append(f.path("name").asString("")).append(": ").append(f.path("oracle_text").asString(""));
            }
            oracleText = sb.toString();
        }
        String typeLine = text(c, "type_line");
        if (typeLine == null && faces.isArray()) typeLine = sameOnBothSides ? text(front, "type_line") : faceTypes(faces);

        return new Object[]{
                text(c, "id"),
                c.has("oracle_id") ? text(c, "oracle_id") : text(front, "oracle_id"),
                c.has("cardmarket_id") ? c.get("cardmarket_id").asInt() : null,
                text(c, "name"),
                text(c, "set"),
                text(c, "set_name"),
                text(c, "collector_number"),
                text(c, "rarity"),
                text(c, "released_at"),
                c.has("mana_cost") ? text(c, "mana_cost") : text(front, "mana_cost"),
                typeLine,
                oracleText,
                c.has("flavor_text") ? text(c, "flavor_text") : text(front, "flavor_text"),
                c.has("artist") ? text(c, "artist") : text(front, "artist"),
                image(images, CARD),
                image(images, LARGE),
                image(images, ART),
                backImages == null ? null : image(backImages, CARD),
                join(c.path("finishes")),
                join(c.path("frame_effects")),
                c.path("promo").asBoolean(false) ? 1 : 0,
                c.path("full_art").asBoolean(false) ? 1 : 0,
                text(c, "scryfall_uri"),
                text(c.path("purchase_uris"), "cardmarket"),
                text(c, "layout"),
                c.path("digital").asBoolean(false) ? 1 : 0,
                text(c, "border_color"),
                join(c.path("promo_types")),
                text(c, "card_back_id"),
                manaValue(c, front),
                colors(c, faces),
                c.path("game_changer").asBoolean(false) ? 1 : 0,
                legalities(c.path("legalities")),
                wubrg(c.path("color_identity")),
                flavorName(c, faces),
                sameOnBothSides ? stats(front) : stats(c, faces),
                image(images, SCANNER),
                backImages == null ? null : image(backImages, SCANNER)
        };
    }

    /** The name printed on a crossover card instead of its own; per face on a double-faced one (" // "). */
    static String flavorName(JsonNode c, JsonNode faces) {
        String own = text(c, "flavor_name");
        if (own != null || !faces.isArray()) return own;
        var names = new ArrayList<String>();
        for (JsonNode f : faces) if (text(f, "flavor_name") != null) names.add(text(f, "flavor_name"));
        return names.isEmpty() ? null : String.join(" // ", names);
    }

    /** Power/toughness, loyalty or defense; with faces one per face, in the type line's order ("0/2 // 5", " // 9/7"). */
    static String stats(JsonNode c, JsonNode faces) {
        if (!faces.isArray() || faces.isEmpty()) return stats(c);
        var perFace = new ArrayList<String>();
        for (JsonNode f : faces) perFace.add(Objects.requireNonNullElse(stats(f), ""));
        return perFace.stream().allMatch(String::isEmpty) ? stats(c) : String.join(" // ", perFace);
    }

    private static String stats(JsonNode face) {
        if (text(face, "power") != null) return text(face, "power") + "/" + text(face, "toughness");
        return text(face, "loyalty") != null ? text(face, "loyalty") : text(face, "defense");
    }

    /** A Scryfall colour list as WUBRG letters in that order ('' = colourless, null = not given). */
    static String wubrg(JsonNode arr) {
        if (!arr.isArray()) return null;
        StringBuilder found = new StringBuilder();
        arr.forEach(v -> found.append(v.asString()));
        return inOrder(found);
    }

    private static String inOrder(StringBuilder letters) {
        StringBuilder out = new StringBuilder();
        for (char ch : CardQuery.WUBRG.toCharArray()) if (letters.indexOf(String.valueOf(ch)) >= 0) out.append(ch);
        return out.toString();
    }

    /**
     * The formats search knows ({@link CardQuery#FORMATS}) as compact JSON, e.g. {"modern":"legal",...}. Scryfall's Duel
     * Commander data follows the official list, ante cards, conspiracies, stickers and the like included, but calls a
     * few digital-only and acorn cards legal. Those are legal in neither Vintage nor Commander, so not here either.
     */
    static String legalities(JsonNode l) {
        if (!l.isObject()) return null;
        StringBuilder sb = new StringBuilder("{");
        for (String f : CardQuery.FORMATS) {
            JsonNode v = l.get(f);
            if (v == null || !v.isString()) continue;
            String standing = v.asString().replaceAll("[^a-z_]", "");
            if (f.equals(CardQuery.DUEL_COMMANDER) && standing.equals("legal")
                    && "not_legal".equals(text(l, "vintage")) && "not_legal".equals(text(l, "commander"))) standing = "not_legal";
            if (sb.length() > 1) sb.append(',');
            sb.append('"').append(f).append("\":\"").append(standing).append('"');
        }
        return sb.append('}').toString();
    }

    /** WUBRG letters in that order; double-faced cards have them per face, so we take both faces together. */
    static String colors(JsonNode c, JsonNode faces) {
        StringBuilder found = new StringBuilder();
        boolean known = false;
        List<JsonNode> sources = new ArrayList<>(List.of(c));
        if (!c.has("colors") && faces.isArray()) faces.forEach(sources::add);
        for (JsonNode n : sources) {
            if (!n.path("colors").isArray()) continue;
            known = true;
            n.path("colors").forEach(v -> found.append(v.asString()));
        }
        return known ? inOrder(found) : null;
    }

    /** Mana value; reversible cards only give it per face. */
    private static Double manaValue(JsonNode c, JsonNode front) {
        JsonNode v = c.has("cmc") ? c.get("cmc") : front.get("cmc");
        return v == null || !v.isNumber() ? null : v.asDouble();
    }

    /** The faces' type lines joined like Scryfall joins them elsewhere ("Creature — Elf // Land"). */
    private static String faceTypes(JsonNode faces) {
        StringJoiner sj = new StringJoiner(" // ");
        boolean any = false;
        for (JsonNode f : faces) {
            String t = text(f, "type_line");
            any |= t != null;
            sj.add(t == null ? "" : t);
        }
        return any ? sj.toString() : null;
    }

    private static String image(JsonNode images, List<String> names) {
        return names.stream().map(name -> text(images, name)).filter(Objects::nonNull).findFirst().orElse(null);
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n == null ? null : n.get(field);
        return v == null || v.isNull() || v.isMissingNode() ? null : v.asString();
    }

    private static String join(JsonNode arr) {
        if (!arr.isArray() || arr.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (JsonNode v : arr) {
            if (!sb.isEmpty()) sb.append(',');
            sb.append(v.asString());
        }
        return sb.toString();
    }
}
