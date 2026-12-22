package dk.renner.vault.sync;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Optional;

/**
 * The SSH key this app uses to push to your backup repository (a GitHub "deploy key").
 * An ECDSA P-256 key pair made with the JDK (GitHub accepts it, and the SSH library can sign with JDK keys of this
 * type, unlike JDK Ed25519 ones), kept in {@code data/sync/} and never synced anywhere.
 * Only the public half is ever shown; you paste it into the repository's deploy keys.
 */
public class SyncKeys {
    private final Path dir;

    public SyncKeys(Path dir) {
        this.dir = dir;
    }

    private Path privateFile() { return dir.resolve("deploy_key.pk8"); }
    private Path publicFile() { return dir.resolve("deploy_key.x509"); }

    public boolean exists() {
        return Files.exists(privateFile()) && Files.exists(publicFile());
    }

    /** Makes a new key pair, replacing any old one (the old public key then stops working). */
    public KeyPair generate() throws IOException, GeneralSecurityException {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("EC");
        gen.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair kp = gen.generateKeyPair();
        Files.createDirectories(dir);
        writePrivate(privateFile(), kp.getPrivate().getEncoded());
        Files.write(publicFile(), kp.getPublic().getEncoded());
        return kp;
    }

    public Optional<KeyPair> load() {
        if (!exists()) return Optional.empty();
        try {
            KeyFactory f = KeyFactory.getInstance("EC");
            PublicKey pub = f.generatePublic(new X509EncodedKeySpec(Files.readAllBytes(publicFile())));
            PrivateKey priv = f.generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(privateFile())));
            return Optional.of(new KeyPair(pub, priv));
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("Can't read the sync key in " + dir + ": " + e.getMessage(), e);
        }
    }

    /** "ecdsa-sha2-nistp256 AAAA... comment", the line you paste into GitHub. */
    public static String openSshPublicKey(PublicKey key, String comment) {
        if (!(key instanceof ECPublicKey ec)) throw new IllegalArgumentException("Not an EC key");
        byte[] point = new byte[65]; // uncompressed point: 0x04 || X || Y, 32 bytes each
        point[0] = 4;
        copyFixed(ec.getW().getAffineX(), point, 1);
        copyFixed(ec.getW().getAffineY(), point, 33);
        var blob = new ByteArrayOutputStream();
        writeString(blob, "ecdsa-sha2-nistp256".getBytes(StandardCharsets.US_ASCII));
        writeString(blob, "nistp256".getBytes(StandardCharsets.US_ASCII));
        writeString(blob, point);
        return "ecdsa-sha2-nistp256 " + Base64.getEncoder().encodeToString(blob.toByteArray())
                + (comment == null ? "" : " " + comment);
    }

    private static void copyFixed(BigInteger v, byte[] out, int offset) {
        byte[] b = v.toByteArray(); // may have a leading 0 or be shorter than 32 bytes
        int n = Math.min(b.length, 32);
        System.arraycopy(b, b.length - n, out, offset + 32 - n, n);
    }

    private static void writeString(ByteArrayOutputStream out, byte[] data) {
        out.write(data.length >>> 24); out.write(data.length >>> 16); out.write(data.length >>> 8); out.write(data.length);
        out.writeBytes(data);
    }

    private static void writePrivate(Path file, byte[] bytes) throws IOException {
        Files.deleteIfExists(file);
        try {
            Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } catch (UnsupportedOperationException e) {
            Files.createFile(file); // Windows: the file sits in your user folder, which is already private to you
        }
        Files.write(file, bytes);
    }
}
