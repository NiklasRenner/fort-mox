package dk.renner.vault.sync;

import dk.renner.vault.AppTest;
import org.eclipse.jgit.junit.ssh.SshTestGitServer;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.file.Path;
import java.security.KeyPair;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** The Backup page's whole life against a real SSH git server: key, connect, sync, restore, another PC's backup, errors. */
class BackupApiTest extends AppTest {
    @Autowired SyncService sync;

    private void refused(MockHttpServletRequestBuilder request, String message) throws Exception {
        mvc.perform(request).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(startsWith(message)));
    }

    private void deck(String name) {
        jdbc.sql("INSERT INTO deck (name, format, created_at, updated_at) VALUES (?, 'modern', '2026-01-01', '2026-01-01')").param(name).update();
    }

    private List<String> decks() {
        return jdbc.sql("SELECT name FROM deck ORDER BY name").query(String.class).list();
    }

    @Test
    void backsUpAndRestores() throws Exception {
        mvc.perform(get("/api/backup/status")).andExpect(jsonPath("$.keyReady").value(false)).andExpect(jsonPath("$.changesPending").value(false));
        mvc.perform(get("/api/backup/history")).andExpect(jsonPath("$", empty()));
        refused(withJson(post("/api/backup/connect"), "{\"url\":\"me/x\"}"), "Use the repository's address");
        refused(withJson(post("/api/backup/connect"), "{\"url\":\"git@github.com:me/x.git\"}"), "Create the key first");
        refused(post("/api/backup/sync"), "Sync isn't set up");
        refused(post("/api/backup/restore/abc"), "Not a version id");

        String publicKey = read(post("/api/backup/key")).get("publicKey").asString();
        assertThat(publicKey).startsWith("ecdsa-sha2-nistp256 ");
        assertThat(read(post("/api/backup/key")).get("publicKey").asString()).isEqualTo(publicKey); // kept

        Path syncDir = dataDir.resolve("sync"), serverDir = dataDir.resolve("test-server");
        KeyPair hostKey = new SyncKeys(serverDir).generate();
        try (Repository remote = new FileRepositoryBuilder().setGitDir(serverDir.resolve("remote.git").toFile()).setBare().build()) {
            remote.create(true);
            var server = new SshTestGitServer("git", new SyncKeys(syncDir).load().orElseThrow().getPublic(), remote, hostKey);
            int port = server.start();
            try {
                GitBackup.trustHost(syncDir, "[localhost]:" + port + " " + SyncKeys.openSshPublicKey(hostKey.getPublic(), null));
                String connect = json(Map.of("url", "ssh://git@localhost:" + port + "/backup.git"));

                // connecting makes the first backup at once
                deck("Burn");
                mvc.perform(withJson(post("/api/backup/connect"), connect)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.awaitingChoice").value(false)).andExpect(jsonPath("$.changesPending").value(false))
                        .andExpect(jsonPath("$.lastSyncAt").isNotEmpty()).andExpect(jsonPath("$.lastError").value(nullValue()));
                String first = read(get("/api/backup/history")).get(0).get("id").asString();
                mvc.perform(post("/api/backup/sync")).andExpect(jsonPath("$.changed").value(false))
                        .andExpect(jsonPath("$.version").doesNotExist());

                deck("Elves");
                mvc.perform(get("/api/backup/status")).andExpect(jsonPath("$.changesPending").value(true));
                mvc.perform(post("/api/backup/sync")).andExpect(jsonPath("$.changed").value(true))
                        .andExpect(jsonPath("$.version.message", startsWith("Synced by hand: ")));
                deck("Goblins");
                sync.autoSync();
                sync.autoSync(); // nothing new
                mvc.perform(get("/api/backup/history")).andExpect(jsonPath("$", hasSize(3)))
                        .andExpect(jsonPath("$[0].message", startsWith("Auto sync: ")))
                        .andExpect(jsonPath("$[2].message", startsWith("First backup: ")));
                mvc.perform(get("/api/backup/history").param("limit", "1")).andExpect(jsonPath("$", hasSize(1)));

                // restoring backs up what you have first, so it can be undone
                deck("Zoo");
                mvc.perform(post("/api/backup/restore/" + first)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.version.message", startsWith("Restored the version from ")));
                assertThat(decks()).containsExactly("Burn");
                mvc.perform(get("/api/backup/history")).andExpect(jsonPath("$", hasSize(5)))
                        .andExpect(jsonPath("$[1].message", startsWith("Before restoring an earlier version: ")));

                // a repository that already has a backup is never overwritten without asking
                mvc.perform(post("/api/backup/disconnect")).andExpect(jsonPath("$.lastSyncAt").value(emptyOrNullString()));
                mvc.perform(withJson(post("/api/backup/connect"), connect)).andExpect(jsonPath("$.awaitingChoice").value(true));
                refused(post("/api/backup/sync"), "The repository already has a backup: restore it or replace it first");
                deck("Mine");
                sync.autoSync(); // waits for the choice too
                mvc.perform(get("/api/backup/history")).andExpect(jsonPath("$", hasSize(5)));
                mvc.perform(post("/api/backup/replace")).andExpect(jsonPath("$.version.message", startsWith("Replaced with the data on this PC: ")));
                assertThat(decks()).containsExactly("Burn", "Mine");
            } finally {
                server.stop();
            }

            // the server is gone: the error is reported and remembered, and history shows the local copy
            mvc.perform(post("/api/backup/sync")).andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.message", startsWith("Sync failed: ")));
            mvc.perform(get("/api/backup/status")).andExpect(jsonPath("$.lastError").isNotEmpty()).andExpect(jsonPath("$.running").value(false));
            mvc.perform(get("/api/backup/history")).andExpect(jsonPath("$", hasSize(6)));
        }
    }
}
