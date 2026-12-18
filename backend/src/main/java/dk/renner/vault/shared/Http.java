package dk.renner.vault.shared;

import java.io.IOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;

/** Minimal HTTP helper. Scryfall asks every client to send a User-Agent and Accept header. */
public final class Http {
    private Http() {}

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .proxy(ProxySelector.getDefault())
            .connectTimeout(Duration.ofSeconds(20))
            .build();

    private static HttpRequest.Builder request(String url) {
        return HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", "mtg-vault/0.1 (personal collection tracker)")
                .header("Accept", "application/json;q=0.9,*/*;q=0.8")
                .timeout(Duration.ofMinutes(10));
    }

    public static String getString(String url) throws IOException, InterruptedException {
        HttpResponse<String> r = CLIENT.send(request(url).build(), HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 200) throw new IOException("GET " + url + " -> HTTP " + r.statusCode());
        return r.body();
    }

    /** The body of a GET, in memory (for small files such as card images). */
    public static byte[] getBytes(String url) throws IOException, InterruptedException {
        HttpResponse<byte[]> r = CLIENT.send(request(url).timeout(Duration.ofMinutes(1)).build(), HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) throw new IOException("GET " + url + " -> HTTP " + r.statusCode());
        return r.body();
    }

    /** Downloads to a temp file next to {@code target}, then moves it into place, so a half download never counts. */
    public static void download(String url, Path target) throws IOException, InterruptedException {
        Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(target.getFileName() + ".part");
        HttpResponse<Path> r = CLIENT.send(request(url).build(), HttpResponse.BodyHandlers.ofFile(tmp));
        if (r.statusCode() != 200) {
            Files.deleteIfExists(tmp);
            throw new IOException("GET " + url + " -> HTTP " + r.statusCode());
        }
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
    }
}
