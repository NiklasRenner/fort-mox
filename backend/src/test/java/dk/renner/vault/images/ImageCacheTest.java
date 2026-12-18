package dk.renner.vault.images;

import dk.renner.vault.config.VaultProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageCacheTest {
    @TempDir Path dir;

    ImageCache cache() {
        return new ImageCache(new VaultProperties(dir, dir.resolve("inbox"), null, null, null, 7, false));
    }

    @Test
    void onlyFetchesFromScryfallImageHosts() {
        var cache = cache();
        for (String url : new String[]{"https://example.com/a.jpg", "http://cards.scryfall.io/a.jpg",
                "https://cards.scryfall.io:8443/a.jpg", "file:///etc/passwd", "https://cards.scryfall.io.evil.com/a.jpg"})
            assertThatThrownBy(() -> cache.get(url)).isInstanceOf(IllegalArgumentException.class);
    }
}
