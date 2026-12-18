package dk.renner.vault.catalog;

import tools.jackson.databind.JsonNode;

/** Maps one Scryfall card JSON object to the columns of scryfall_card. Pure: easy to test. */
final class ScryfallCardMapper {
    private ScryfallCardMapper() {}

    static final String INSERT_SQL = """
            INSERT OR REPLACE INTO scryfall_card (id, oracle_id, cardmarket_id, name, set_code, set_name, collector_number,
                rarity, released_at, mana_cost, type_line, oracle_text, flavor_text, artist, image_normal, image_large,
                image_art_crop, image_back, finishes, frame_effects, promo, full_art, scryfall_uri, cardmarket_uri,
                layout, digital, border_color, promo_types, card_back_id)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""";

    static Object[] toRow(JsonNode c) {
        JsonNode faces = c.path("card_faces");
        JsonNode front = faces.isArray() && !faces.isEmpty() ? faces.get(0) : c;
        JsonNode images = c.has("image_uris") ? c.path("image_uris") : front.path("image_uris");
        JsonNode backImages = faces.isArray() && faces.size() > 1 ? faces.get(1).path("image_uris") : null;

        String oracleText = text(c, "oracle_text");
        if (oracleText == null && faces.isArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonNode f : faces) {
                if (!sb.isEmpty()) sb.append("\n—\n");
                sb.append(f.path("name").asString("")).append(": ").append(f.path("oracle_text").asString(""));
            }
            oracleText = sb.toString();
        }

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
                text(c, "type_line"),
                oracleText,
                c.has("flavor_text") ? text(c, "flavor_text") : text(front, "flavor_text"),
                c.has("artist") ? text(c, "artist") : text(front, "artist"),
                text(images, "normal"),
                text(images, "large"),
                text(images, "art_crop"),
                backImages == null ? null : text(backImages, "normal"),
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
                text(c, "card_back_id")
        };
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
