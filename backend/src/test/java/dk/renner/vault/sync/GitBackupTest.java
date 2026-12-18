package dk.renner.vault.sync;

import org.eclipse.jgit.junit.ssh.SshTestGitServer;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.security.KeyPair;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Pushes to a real SSH git server (JGit's test server) with a deploy key, like GitHub would. */
class GitBackupTest {
    @TempDir Path tmp;
    private SshTestGitServer server;
    private Repository remote;
    private KeyPair key;
    private String url;

    @BeforeEach
    void startServer() throws Exception {
        remote = new FileRepositoryBuilder().setGitDir(tmp.resolve("remote.git").toFile()).setBare().build();
        remote.create(true);
        key = new SyncKeys(tmp.resolve("pc1")).generate();
        KeyPair hostKey = new SyncKeys(tmp.resolve("server")).generate(); // any EC P-256 pair will do
        server = new SshTestGitServer("git", key.getPublic(), remote, hostKey);
        int port = server.start();
        url = "ssh://git@localhost:" + port + "/backup.git";
        String hostLine = "[localhost]:" + port + " " + SyncKeys.openSshPublicKey(hostKey.getPublic(), null);
        GitBackup.trustHost(tmp.resolve("pc1"), hostLine);
        GitBackup.trustHost(tmp.resolve("pc2"), hostLine);
    }

    @AfterEach
    void stop() throws Exception {
        server.stop();
        remote.close();
    }

    @Test
    void pushesVersionsAndReadsThemBack() throws Exception {
        try (GitBackup git = new GitBackup(tmp.resolve("pc1"), url, key)) {
            git.fetch(); // empty repository
            assertThat(git.head()).isNull();

            var v1 = git.commitAndPush(Map.of("collection.jsonl", "{\"a\":1}\n", "README.md", "hi\n"), "First");
            assertThat(v1).isNotNull();
            assertThat(git.commitAndPush(Map.of("collection.jsonl", "{\"a\":1}\n", "README.md", "hi\n"), "Same")).isNull();
            var v2 = git.commitAndPush(Map.of("collection.jsonl", "{\"a\":2}\n", "README.md", "hi\n"), "Second");

            assertThat(git.history(10)).extracting(GitBackup.Version::message).containsExactly("Second", "First");
            assertThat(git.read(v1.id())).containsEntry("collection.jsonl", "{\"a\":1}\n");
            assertThat(remote.resolve("refs/heads/main").getName()).isEqualTo(v2.id());
        }
    }

    @Test
    void anotherPcSeesTheHistoryAndBuildsOnIt() throws Exception {
        try (GitBackup pc1 = new GitBackup(tmp.resolve("pc1"), url, key)) {
            pc1.fetch();
            pc1.commitAndPush(Map.of("a.txt", "1"), "From PC 1");
        }
        try (GitBackup pc2 = new GitBackup(tmp.resolve("pc2"), url, key)) {
            pc2.fetch();
            assertThat(pc2.history(10)).extracting(GitBackup.Version::message).containsExactly("From PC 1");
            pc2.commitAndPush(Map.of("a.txt", "2"), "From PC 2"); // fast-forward on top of PC 1's commit
        }
        try (GitBackup pc1 = new GitBackup(tmp.resolve("pc1"), url, key)) {
            pc1.fetch();
            assertThat(pc1.history(10)).extracting(GitBackup.Version::message).containsExactly("From PC 2", "From PC 1");
        }
    }

    @Test
    void refusesAnUnknownServer() throws Exception {
        Path stranger = tmp.resolve("pc3"); // no known_hosts entry for the test server
        try (GitBackup git = new GitBackup(stranger, url, key)) {
            assertThatThrownBy(git::fetch).isInstanceOf(Exception.class);
        }
    }

    @Test
    void refusesAWrongKey() throws Exception {
        KeyPair other = new SyncKeys(tmp.resolve("other")).generate();
        try (GitBackup git = new GitBackup(tmp.resolve("pc2"), url, other)) {
            assertThatThrownBy(git::fetch).isInstanceOf(Exception.class);
        }
    }

    @Test
    void publicKeyIsInOpenSshFormat() throws Exception {
        String line = SyncKeys.openSshPublicKey(key.getPublic(), "vault-backup");
        assertThat(line).startsWith("ecdsa-sha2-nistp256 AAAAE2VjZHNhLXNoYTItbmlzdHAyNTYAAAAIbmlzdHAyNTYAAABBB").endsWith(" vault-backup");
        assertThat(new SyncKeys(tmp.resolve("pc1")).load()).get()
                .satisfies(k -> assertThat(k.getPublic().getEncoded()).isEqualTo(key.getPublic().getEncoded()));
    }

    @Test
    void acceptsTheAddressGithubShows() {
        assertThat(SyncService.normalizeUrl("https://github.com/me/vault-backup")).isEqualTo("git@github.com:me/vault-backup.git");
        assertThat(SyncService.normalizeUrl("https://github.com/me/vault-backup.git/")).isEqualTo("git@github.com:me/vault-backup.git");
        assertThat(SyncService.normalizeUrl("git@github.com:me/x.git")).isEqualTo("git@github.com:me/x.git");
        assertThatThrownBy(() -> SyncService.normalizeUrl("me/x")).isInstanceOf(IllegalArgumentException.class);
        assertThat(SyncService.candidates("git@github.com:me/x.git"))
                .containsExactly("git@github.com:me/x.git", "ssh://git@ssh.github.com:443/me/x.git");
    }
}
