package dk.renner.vault.scans;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

/** Cleans what the Scan page sends: known values for finish and sleeve, short trimmed text, blank means none. */
public final class ScanTags {
    private ScanTags() {}

    public static final Set<String> FINISHES = Set.of("nonfoil", "foil", "etched");
    public static final Set<String> SLEEVES = Set.of("none", "single", "double");

    /**
     * The finish a scanned card gets until the user says otherwise: normal when the printing comes in normal (or
     * Scryfall doesn't say), else its first finish (a foil-only printing is foil).
     */
    public static String defaultFinish(String printingFinishes) {
        if (printingFinishes == null || printingFinishes.isBlank()) return "nonfoil";
        var list = Arrays.stream(printingFinishes.split(",")).map(String::strip).filter(FINISHES::contains).toList();
        return list.isEmpty() || list.contains("nonfoil") ? "nonfoil" : list.getFirst();
    }

    public static ScanRepository.Tags clean(Integer idProduct, String printingId, String finish, String sleeve,
                                            String lighting, String notes) {
        return new ScanRepository.Tags(
                idProduct,
                text(printingId, 64),
                oneOf(finish, FINISHES, "finish"),
                oneOf(sleeve, SLEEVES, "sleeve"),
                text(lighting, 64),
                text(notes, 1000));
    }

    static String text(String s, int max) {
        if (s == null || s.isBlank()) return null;
        String t = s.strip();
        return t.length() > max ? t.substring(0, max) : t;
    }

    static String oneOf(String s, Set<String> allowed, String what) {
        String t = text(s, 32);
        if (t == null) return null;
        t = t.toLowerCase(Locale.ROOT);
        if (!allowed.contains(t)) throw new IllegalArgumentException("Unknown " + what + ": " + s);
        return t;
    }

    /** File extension for a photo, from its content type, else its name; "img" when neither says. */
    public static String extension(String contentType, String originalName) {
        String ct = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        switch (ct) {
            case "image/jpeg", "image/jpg", "image/pjpeg": return "jpg";
            case "image/png": return "png";
            case "image/webp": return "webp";
            case "image/heic": return "heic";
            case "image/heif": return "heif";
            case "image/gif": return "gif";
            default: break;
        }
        if (originalName != null) {
            int dot = originalName.lastIndexOf('.');
            if (dot >= 0 && dot < originalName.length() - 1) {
                String ext = originalName.substring(dot + 1).toLowerCase(Locale.ROOT);
                if (ext.matches("[a-z0-9]{1,5}")) return ext.equals("jpeg") ? "jpg" : ext;
            }
        }
        return "img";
    }
}
