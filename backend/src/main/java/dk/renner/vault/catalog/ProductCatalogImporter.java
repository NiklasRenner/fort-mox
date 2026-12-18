package dk.renner.vault.catalog;

import dk.renner.vault.ingest.FileImporter;
import dk.renner.vault.ingest.FileKind;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.json.JsonFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Imports Cardmarket's products_singles_*.json (names of every MTG single by idProduct). Upserts. */
@Component
public class ProductCatalogImporter implements FileImporter {
    private static final JsonFactory JSON = new JsonFactory();
    private final JdbcTemplate jdbc;

    public ProductCatalogImporter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public FileKind kind() {
        return FileKind.PRODUCT_CATALOG;
    }

    @Override
    public Counts importFile(Path file, long sourceFileId) {
        int before = count();
        int total = 0;
        List<Object[]> batch = new ArrayList<>();
        try (InputStream in = dk.renner.vault.shared.Inputs.open(file);
             JsonParser p = JSON.createParser(ObjectReadContext.empty(), in)) {
            while (p.nextToken() != null) {
                if (p.currentToken() == JsonToken.PROPERTY_NAME && "products".equals(p.currentName())) {
                    p.nextToken(); // START_ARRAY
                    while (p.nextToken() == JsonToken.START_OBJECT) {
                        Object[] row = new Object[5];
                        while (p.nextToken() == JsonToken.PROPERTY_NAME) {
                            String f = p.currentName();
                            p.nextToken();
                            switch (f) {
                                case "idProduct" -> row[0] = p.getIntValue();
                                case "name" -> row[1] = p.getValueAsString();
                                case "idExpansion" -> row[2] = p.getIntValue();
                                case "idMetacard" -> row[3] = p.getIntValue();
                                case "dateAdded" -> row[4] = p.getValueAsString();
                                default -> p.skipChildren();
                            }
                        }
                        batch.add(row);
                        total++;
                        if (batch.size() == 5_000) flush(batch);
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        flush(batch);
        int added = count() - before;
        return new Counts(added, total - added, total + " products (" + added + " new)");
    }

    private void flush(List<Object[]> batch) {
        jdbc.batchUpdate("""
                INSERT INTO cm_product (id_product, name, id_expansion, id_metacard, date_added) VALUES (?,?,?,?,?)
                ON CONFLICT(id_product) DO UPDATE SET name = excluded.name, id_expansion = excluded.id_expansion,
                    id_metacard = excluded.id_metacard, date_added = excluded.date_added""", batch);
        batch.clear();
    }

    private int count() {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM cm_product", Integer.class);
        return n == null ? 0 : n;
    }
}
