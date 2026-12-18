package dk.renner.vault.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;

/**
 * Everything configurable lives here and in application.yml.
 *
 * @param dataDir            where the SQLite database and downloaded files live
 * @param inboxDir           folder that "Scan folder" imports from (drop anything in it)
 * @param priceGuideUrl      Cardmarket's daily price guide
 * @param productCatalogUrl  Cardmarket's product list for singles
 * @param scryfallBulkUrl    Scryfall's bulk-data index
 * @param scryfallMaxAgeDays refresh Scryfall data when it is older than this
 * @param autoDownload       download the price guide on a schedule and Scryfall/catalog when stale
 */
@ConfigurationProperties(prefix = "vault")
public record VaultProperties(
        Path dataDir,
        Path inboxDir,
        String priceGuideUrl,
        String productCatalogUrl,
        String scryfallBulkUrl,
        int scryfallMaxAgeDays,
        boolean autoDownload
) {
    public Path databaseFile() {
        return dataDir.resolve("vault.db");
    }

    public Path downloadsDir() {
        return dataDir.resolve("downloads");
    }
}
