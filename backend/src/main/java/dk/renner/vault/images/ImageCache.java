package dk.renner.vault.images;

import dk.renner.vault.config.VaultProperties;
import dk.renner.vault.shared.Http;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Card art and mana symbols, fetched from Scryfall's image servers once and then served from data/images.
 * Only Scryfall's image hosts are allowed, so this can't be used to fetch anything else. The files are a cache:
 * deleting the folder just means images are downloaded again; they aren't part of the backup.
 */
@Service
public class ImageCache {
    static final Set<String> HOSTS = Set.of("cards.scryfall.io", "svgs.scryfall.io", "backs.scryfall.io");

    private final Path dir;
    private final ConcurrentHashMap<String, Object> locks = new ConcurrentHashMap<>();

    public ImageCache(VaultProperties props) {
        this.dir = props.dataDir().resolve("images");
    }

    public record Image(Path file, String contentType) {}

    /** The local copy of {@code url}, downloading it first if needed. */
    public Image get(String url) throws IOException, InterruptedException {
        URI uri = URI.create(url);
        if (!"https".equals(uri.getScheme()) || !HOSTS.contains(uri.getHost()) || uri.getPort() != -1)
            throw new IllegalArgumentException("Not a Scryfall image");
        String ext = extension(uri.getPath());
        // the query (?1783...) is Scryfall's version stamp: a new one means a new picture, so it's part of the key
        Path file = dir.resolve(uri.getHost()).resolve(sha256(url).substring(0, 2)).resolve(sha256(url) + ext);
        if (!Files.exists(file)) {
            synchronized (locks.computeIfAbsent(url, k -> new Object())) {
                try {
                    if (!Files.exists(file)) Http.download(url, file);
                } finally {
                    locks.remove(url);
                }
            }
        }
        return new Image(file, switch (ext) {
            case ".png" -> "image/png";
            case ".svg" -> "image/svg+xml";
            default -> "image/jpeg";
        });
    }

    private static String extension(String path) {
        String p = path.toLowerCase();
        if (p.endsWith(".png")) return ".png";
        if (p.endsWith(".svg")) return ".svg";
        return ".jpg";
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
