package dk.renner.vault.sync;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.*;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.transport.*;
import org.eclipse.jgit.transport.sshd.SshdSessionFactory;
import org.eclipse.jgit.transport.sshd.SshdSessionFactoryBuilder;
import org.eclipse.jgit.treewalk.TreeWalk;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.time.Instant;
import java.util.*;

/**
 * The git side of sync: a local bare repository in {@code data/sync/repo.git} that mirrors your backup repository.
 * Every sync writes the snapshot files as one commit on top of the remote's latest commit and pushes it, so pushes
 * are always fast-forwards and nothing in the history is ever rewritten. Talks SSH itself (JGit + Apache MINA),
 * so no git or ssh install is needed.
 */
public class GitBackup implements AutoCloseable {
    public static final String BRANCH = "main";
    private static final String REMOTE_REF = "refs/remotes/origin/" + BRANCH;
    private static final String LOCAL_REF = "refs/heads/" + BRANCH;
    private static final PersonIdent AUTHOR_TEMPLATE = new PersonIdent("Fort Mox", "vault@localhost");

    /** GitHub's published SSH host keys (checked against docs.github.com fingerprints, Dec 2026). */
    static final List<String> GITHUB_HOST_KEYS = List.of(
            "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl",
            "ecdsa-sha2-nistp256 AAAAE2VjZHNhLXNoYTItbmlzdHAyNTYAAAAIbmlzdHAyNTYAAABBBEmKSENjQEezOmxkZMy7opKgwFB9nkt5YRrYMjNuG5N87uRgg6CLrbo5wAdT/y6v0mKV0U2w0WZ2YB/++Tpockg=");

    public record Version(String id, String message, Instant time) {}

    private final Repository repo;
    private final SshdSessionFactory ssh;
    private final String remoteUrl;

    /**
     * @param dir        folder for the bare repository, ssh known_hosts etc.
     * @param remoteUrl  e.g. git@github.com:you/vault-backup.git
     * @param key        the deploy key
     */
    public GitBackup(Path dir, String remoteUrl, KeyPair key) throws IOException {
        this.remoteUrl = remoteUrl;
        Path sshDir = dir.resolve("ssh");
        Files.createDirectories(sshDir);
        seedKnownHosts(sshDir.resolve("known_hosts"));
        File gitDir = dir.resolve("repo.git").toFile();
        Repository r = new FileRepositoryBuilderCompat(gitDir).build();
        if (!gitDir.exists()) r.create(true);
        this.repo = r;
        StoredConfig cfg = repo.getConfig();
        cfg.setString("remote", "origin", "url", remoteUrl);
        cfg.setString("remote", "origin", "fetch", "+refs/heads/*:refs/remotes/origin/*");
        cfg.save();
        this.ssh = new SshdSessionFactoryBuilder()
                .setHomeDirectory(dir.toFile())
                .setSshDirectory(sshDir.toFile())
                .setDefaultKeysProvider(ignored -> List.of(key))
                .setDefaultKnownHostsFiles(d -> List.of(sshDir.resolve("known_hosts")))
                .setPreferredAuthentications("publickey")
                .setConfigFile(d -> sshDir.resolve("config").toFile()) // our own, usually absent: ignore the user's ~/.ssh/config
                .build(null);
    }

    /** Lets tests (or other hosts) trust an extra server key, in known_hosts format: "host keytype base64". */
    public static void trustHost(Path dir, String knownHostsLine) throws IOException {
        Path file = dir.resolve("ssh").resolve("known_hosts");
        Files.createDirectories(file.getParent());
        seedKnownHosts(file);
        Files.writeString(file, knownHostsLine + "\n", StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.APPEND);
    }

    private static void seedKnownHosts(Path file) throws IOException {
        if (Files.exists(file)) return;
        var sb = new StringBuilder();
        for (String k : GITHUB_HOST_KEYS) {
            sb.append("github.com ").append(k).append('\n');
            sb.append("[ssh.github.com]:443 ").append(k).append('\n');
        }
        Files.writeString(file, sb.toString());
    }

    /** Gets the latest commits from the backup repository. */
    public void fetch() throws Exception {
        try (Git git = new Git(repo)) {
            git.fetch().setRemote("origin").setTransportConfigCallback(this::configure).call();
        }
    }

    /** The newest commit, preferring what's on the remote (another PC may have synced). Null for an empty repo. */
    public ObjectId head() throws IOException {
        ObjectId remote = repo.resolve(REMOTE_REF);
        return remote != null ? remote : repo.resolve(LOCAL_REF);
    }

    /**
     * Commits {@code files} as the whole content of the repository, on top of {@link #head()}, and pushes it.
     * Does nothing (and returns null) if the files are identical to the head's.
     */
    public Version commitAndPush(Map<String, String> files, String message) throws Exception {
        ObjectId parent = head();
        ObjectId commitId;
        try (ObjectInserter ins = repo.newObjectInserter(); RevWalk walk = new RevWalk(repo)) {
            TreeFormatter tree = new TreeFormatter();
            for (var e : new TreeMap<>(files).entrySet()) { // git wants tree entries sorted by name
                tree.append(e.getKey(), FileMode.REGULAR_FILE, ins.insert(Constants.OBJ_BLOB, e.getValue().getBytes(StandardCharsets.UTF_8)));
            }
            ObjectId treeId = ins.insert(tree);
            if (parent != null && walk.parseCommit(parent).getTree().getId().equals(treeId)) return null;

            CommitBuilder cb = new CommitBuilder();
            cb.setTreeId(treeId);
            if (parent != null) cb.setParentId(parent);
            PersonIdent who = new PersonIdent(AUTHOR_TEMPLATE, Instant.now(), java.time.ZoneId.systemDefault());
            cb.setAuthor(who);
            cb.setCommitter(who);
            cb.setMessage(message);
            commitId = ins.insert(cb);
            ins.flush();
        }
        RefUpdate ru = repo.updateRef(LOCAL_REF);
        ru.setNewObjectId(commitId);
        ru.setForceUpdate(true); // our local branch just follows whatever we last pushed
        ru.update();

        try (Git git = new Git(repo)) {
            Iterable<PushResult> results = git.push().setRemote("origin")
                    .setRefSpecs(new RefSpec(LOCAL_REF + ":" + LOCAL_REF))
                    .setTransportConfigCallback(this::configure).call();
            for (PushResult pr : results) {
                for (RemoteRefUpdate u : pr.getRemoteUpdates()) {
                    if (u.getStatus() != RemoteRefUpdate.Status.OK && u.getStatus() != RemoteRefUpdate.Status.UP_TO_DATE) {
                        throw new IOException("Push was refused (" + u.getStatus() + ")"
                                + (u.getMessage() == null ? "" : ": " + u.getMessage()));
                    }
                }
            }
        }
        RefUpdate tracking = repo.updateRef(REMOTE_REF);
        tracking.setNewObjectId(commitId);
        tracking.setForceUpdate(true);
        tracking.update();
        return version(commitId);
    }

    /** Newest first. */
    public List<Version> history(int limit) throws IOException {
        ObjectId start = head();
        if (start == null) return List.of();
        List<Version> out = new ArrayList<>();
        try (RevWalk walk = new RevWalk(repo)) {
            walk.markStart(walk.parseCommit(start));
            for (RevCommit c : walk) {
                out.add(toVersion(c));
                if (out.size() >= limit) break;
            }
        }
        return out;
    }

    /** The files of one commit. */
    public Map<String, String> read(String commitId) throws IOException {
        Map<String, String> files = new LinkedHashMap<>();
        try (RevWalk walk = new RevWalk(repo)) {
            RevCommit c = walk.parseCommit(repo.resolve(commitId));
            try (TreeWalk tw = new TreeWalk(repo)) {
                tw.addTree(c.getTree());
                tw.setRecursive(true);
                while (tw.next()) {
                    files.put(tw.getPathString(), new String(repo.open(tw.getObjectId(0)).getBytes(), StandardCharsets.UTF_8));
                }
            }
        }
        return files;
    }

    public Version version(ObjectId id) throws IOException {
        try (RevWalk walk = new RevWalk(repo)) {
            return toVersion(walk.parseCommit(id));
        }
    }

    private static Version toVersion(RevCommit c) {
        return new Version(c.getName(), c.getShortMessage(), c.getAuthorIdent().getWhenAsInstant());
    }

    private void configure(Transport t) {
        if (t instanceof SshTransport s) s.setSshSessionFactory(ssh);
        t.setTimeout(30);
    }

    public String remoteUrl() {
        return remoteUrl;
    }

    @Override
    public void close() {
        repo.close();
        ssh.close();
    }

    /** Small wrapper so the constructor reads simply. */
    private static final class FileRepositoryBuilderCompat {
        private final File gitDir;
        FileRepositoryBuilderCompat(File gitDir) { this.gitDir = gitDir; }
        Repository build() throws IOException {
            return new org.eclipse.jgit.storage.file.FileRepositoryBuilder().setGitDir(gitDir).setBare().build();
        }
    }
}
