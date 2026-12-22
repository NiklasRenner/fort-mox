package dk.renner.vault.images;

import dk.renner.vault.config.VaultProperties;
import dk.renner.vault.shared.Hashing;
import dk.renner.vault.shared.Http;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Card art and mana symbols, fetched from Scryfall's image servers once and then served from data/images.
 * Only Scryfall's image hosts are allowed, so this can't be used to fetch anything else. The files are a cache:
 * deleting the folder just means images are downloaded again; they aren't part of the backup.
 */
@Service
public class ImageCache {
    static final Set<String> HOSTS = Set.of("cards.scryfall.io", "svgs.scryfall.io", "backs.scryfall.io");

    /**
     * Scryfall's old picture sizes, which it drops after 1 January 2027, and what to try instead, best first: the WebP
     * that took over, and for "large" the JPEG that stays (in December 2026 card backs had no WebP yet).
     */
    private static final Map<String, List<String>> REPLACED = Map.of("normal", List.of("grid/webp"),
            "large", List.of("display/webp", "normal/jpg"), "art_crop", List.of("art/webp"));

    private static final Pattern OLD_SIZE =
            Pattern.compile("(https://(?:cards|backs)\\.scryfall\\.io/)(normal|large|art_crop)(/.+)\\.jpg((?:\\?.*)?)");

    /** Fetches an address into a file; throws when that fails. */
    interface Download {
        void to(String url, Path file) throws IOException, InterruptedException;
    }

    private final Path dir;
    private final Download download;
    private final ConcurrentHashMap<String, Object> locks = new ConcurrentHashMap<>();

    @Autowired
    public ImageCache(VaultProperties props) {
        this(props, Http::download);
    }

    ImageCache(VaultProperties props, Download download) {
        this.download = download;
        this.dir = props.dataDir().resolve("images");
    }

    public record Image(Path file, String contentType) {}

    /**
     * The local copy of {@code url}, downloading it first if needed. An address in one of Scryfall's old sizes that no
     * longer works gives the picture that replaced it.
     */
    public Image get(String url) throws IOException, InterruptedException {
        try {
            return find(url);
        } catch (IOException e) {
            for (String newer : replacements(url)) {
                try {
                    return find(newer);
                } catch (IOException next) {
                    e.addSuppressed(next);
                }
            }
            throw e;
        }
    }

    /** ".../art_crop/front/a/b/ab.jpg?1783" as ".../art/front/a/b/ab.webp?1783"; empty when it isn't an old size. */
    static List<String> replacements(String url) {
        var old = OLD_SIZE.matcher(url);
        if (!old.matches()) return List.of();
        return REPLACED.get(old.group(2)).stream().map(size -> size.split("/"))
                .map(size -> old.group(1) + size[0] + old.group(3) + "." + size[1] + old.group(4)).toList();
    }

    private Image find(String url) throws IOException, InterruptedException {
        URI uri = URI.create(url);
        if (!"https".equals(uri.getScheme()) || !HOSTS.contains(uri.getHost()) || uri.getPort() != -1)
            throw new IllegalArgumentException("Not a Scryfall image");
        String ext = extension(uri.getPath());
        // the query (?1783...) is Scryfall's version stamp: a new one means a new picture, so it's part of the key
        String key = Hashing.sha256(url);
        Path file = dir.resolve(uri.getHost()).resolve(key.substring(0, 2)).resolve(key + ext);
        if (!Files.exists(file)) {
            synchronized (locks.computeIfAbsent(url, k -> new Object())) {
                try {
                    if (!Files.exists(file)) download.to(url, file);
                } finally {
                    locks.remove(url);
                }
            }
        }
        return new Image(file, switch (ext) {
            case ".png" -> "image/png";
            case ".svg" -> "image/svg+xml";
            case ".webp" -> "image/webp";
            default -> "image/jpeg";
        });
    }

    private static String extension(String path) {
        String p = path.toLowerCase();
        if (p.endsWith(".png")) return ".png";
        if (p.endsWith(".svg")) return ".svg";
        if (p.endsWith(".webp")) return ".webp";
        return ".jpg";
    }
}
