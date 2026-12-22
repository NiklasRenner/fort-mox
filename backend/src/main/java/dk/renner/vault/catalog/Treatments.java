package dk.renner.vault.catalog;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The special foil treatments, as Scryfall names them in a printing's promo_types. Cardmarket often sells such a
 * foil as its own listing next to the printing's regular one (LotR silver foil, MH3 ripple foil, surge foils).
 * Listing finishes (product.finish) use these codes; frontend/src/lib/listings.ts has the same labels.
 */
public final class Treatments {
    private Treatments() {}

    /** Scryfall code → label, most specific first (a printing names at most one of these in practice). */
    public static final Map<String, String> FOILS = new LinkedHashMap<>();
    static {
        FOILS.put("doublerainbow", "Double rainbow foil");
        FOILS.put("surgefoil", "Surge foil");
        FOILS.put("silverfoil", "Silver foil");
        FOILS.put("ripplefoil", "Ripple foil");
        FOILS.put("galaxyfoil", "Galaxy foil");
        FOILS.put("rainbowfoil", "Rainbow foil");
        FOILS.put("halofoil", "Halo foil");
        FOILS.put("textured", "Textured foil");
        FOILS.put("stepandcompleat", "Step-and-compleat foil");
        FOILS.put("fracturefoil", "Fracture foil");
        FOILS.put("raisedfoil", "Raised foil");
        FOILS.put("manafoil", "Mana foil");
        FOILS.put("gilded", "Gilded foil");
        FOILS.put("confettifoil", "Confetti foil");
        FOILS.put("neonink", "Neon ink foil");
        FOILS.put("oilslick", "Oil slick foil");
        FOILS.put("invisibleink", "Invisible ink foil");
        FOILS.put("facetfoil", "Facet foil");
        FOILS.put("dazzlefoil", "Dazzle foil");
        FOILS.put("dragonscalefoil", "Dragon scale foil");
        FOILS.put("cosmicfoil", "Cosmic foil");
        FOILS.put("singularityfoil", "Singularity foil");
        FOILS.put("chocobotrackfoil", "Chocobo track foil");
        FOILS.put("firstplacefoil", "First place foil");
        FOILS.put("embossed", "Embossed foil");
    }

    /** The foil treatment among Scryfall's promo_types ("silverfoil,scroll,boosterfun" → silverfoil), or null. */
    public static String foilTreatment(String promoTypes) {
        if (promoTypes == null) return null;
        var types = Set.of(promoTypes.split(","));
        return FOILS.keySet().stream().filter(types::contains).findFirst().orElse(null);
    }

    /** SQL expression giving the lower-case label of a treatment code column, or 'foil'. */
    public static String labelSql(String column) {
        return FOILS.entrySet().stream()
                .map(e -> "WHEN '" + e.getKey() + "' THEN '" + e.getValue().toLowerCase() + "'")
                .collect(Collectors.joining(" ", "(CASE " + column + " ", " ELSE 'foil' END)"));
    }
}
