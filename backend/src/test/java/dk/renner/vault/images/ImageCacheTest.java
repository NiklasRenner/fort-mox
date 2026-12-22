package dk.renner.vault.images;

import dk.renner.vault.config.VaultProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;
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

    @Test
    void anOldSizeScryfallDroppedGivesThePictureThatReplacedIt() throws Exception {
        var asked = new ArrayList<String>();
        var cache = new ImageCache(new VaultProperties(dir, dir.resolve("inbox"), null, null, null, 7, false), (url, file) -> {
            asked.add(url);
            if (!url.contains("/normal/")) throw new IOException("404");
            Files.createDirectories(file.getParent());
            Files.writeString(file, "a picture");
        });

        var image = cache.get("https://backs.scryfall.io/large/0/a/0aeebaf5.jpg");

        assertThat(asked).containsExactly("https://backs.scryfall.io/large/0/a/0aeebaf5.jpg",
                "https://backs.scryfall.io/display/0/a/0aeebaf5.webp", "https://backs.scryfall.io/normal/0/a/0aeebaf5.jpg");
        assertThat(image.contentType()).isEqualTo("image/jpeg");
        assertThat(image.file()).hasContent("a picture");
    }

    @Test
    void onlyOldSizesHaveAReplacement() {
        assertThat(ImageCache.replacements("https://cards.scryfall.io/art_crop/front/a/b/ab.jpg?1783"))
                .containsExactly("https://cards.scryfall.io/art/front/a/b/ab.webp?1783");
        assertThat(ImageCache.replacements("https://cards.scryfall.io/grid/front/a/b/ab.webp?1783")).isEmpty();
        assertThat(ImageCache.replacements("https://svgs.scryfall.io/card-symbols/R.svg")).isEmpty();
    }
}
