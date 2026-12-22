package dk.renner.vault.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

import java.io.IOException;
import java.nio.file.Files;
import javax.sql.DataSource;

@Configuration
public class DatabaseConfig {

    @Bean
    public DataSource dataSource(VaultProperties props) throws IOException {
        Files.createDirectories(props.dataDir());
        Files.createDirectories(props.downloadsDir());
        if (props.inboxDir() != null) Files.createDirectories(props.inboxDir());

        SQLiteConfig sqlite = new SQLiteConfig();
        sqlite.setJournalMode(SQLiteConfig.JournalMode.WAL);   // readers don't block the writer
        sqlite.setSynchronous(SQLiteConfig.SynchronousMode.NORMAL);
        sqlite.enforceForeignKeys(true);
        // Background imports and rebuilds can hold the write lock for a while (longer on a slow disk):
        // a second writer waits for it instead of failing. Readers never wait in WAL mode.
        sqlite.setBusyTimeout(600_000);
        // Transactions take the write lock when they start. A deferred one that reads first and then writes
        // fails at once (SQLITE_BUSY, no waiting) if another writer committed in between.
        sqlite.setTransactionMode(SQLiteConfig.TransactionMode.IMMEDIATE);
        // SQLite's default page cache is 2 MB a connection; search reads all of card_search (~100k rows) on most
        // queries, and from disk pages every time with the default. 64 MB keeps it in memory: 3-4x faster searches.
        sqlite.setCacheSize(-65_536);
        // The WAL file is reused, never shrunk: one big rebuild (re-link, search index) left it at 800 MB for good.
        // With a limit, SQLite truncates it back to 64 MB after each checkpoint.
        sqlite.setJournalSizeLimit(64 * 1024 * 1024);

        SQLiteDataSource raw = new SQLiteDataSource(sqlite);
        raw.setUrl("jdbc:sqlite:" + props.databaseFile().toAbsolutePath());

        HikariConfig pool = new HikariConfig();
        pool.setDataSource(raw);
        // Enough for the background writers plus the handful of parallel requests a page makes
        pool.setMaximumPoolSize(10);
        pool.setConnectionTimeout(120_000);
        pool.setPoolName("vault-sqlite");
        return new HikariDataSource(pool);
    }
}
