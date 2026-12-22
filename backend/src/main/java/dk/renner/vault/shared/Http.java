package dk.renner.vault.shared;

import java.io.IOException;
import java.io.InputStream;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Properties;

/** Minimal HTTP helper. Scryfall asks every client to send a User-Agent and Accept header. */
public final class Http {
    private Http() {}

    /** Names this app and its version (build.gradle), as Scryfall asks of programs that use its data and pictures. */
    static final String USER_AGENT = "FortMox/" + version() + " (Magic card collection app)";

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .proxy(ProxySelector.getDefault())
            .connectTimeout(Duration.ofSeconds(20))
            .build();

    /** From the file Gradle's bootBuildInfo writes; "dev" when an IDE runs the classes without it. */
    private static String version() {
        try (InputStream in = Http.class.getResourceAsStream("/META-INF/build-info.properties")) {
            var info = new Properties();
            if (in != null) info.load(in);
            return info.getProperty("build.version", "dev");
        } catch (IOException e) {
            return "dev";
        }
    }

    private static HttpRequest.Builder request(String url) {
        return HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json;q=0.9,*/*;q=0.8")
                .timeout(Duration.ofMinutes(10));
    }

    public static String getString(String url) throws IOException, InterruptedException {
        return body(url, CLIENT.send(request(url).build(), HttpResponse.BodyHandlers.ofString()));
    }

    /** The body of a GET, in memory (for small files such as card images). */
    public static byte[] getBytes(String url) throws IOException, InterruptedException {
        return body(url, CLIENT.send(request(url).timeout(Duration.ofMinutes(1)).build(), HttpResponse.BodyHandlers.ofByteArray()));
    }

    /** Downloads to a temp file next to {@code target}, then moves it into place, so a half download never counts. */
    public static void download(String url, Path target) throws IOException, InterruptedException {
        Files.createDirectories(target.getParent());
        Path tmp = target.resolveSibling(target.getFileName() + ".part");
        HttpResponse<Path> response = CLIENT.send(request(url).build(), HttpResponse.BodyHandlers.ofFile(tmp));
        if (response.statusCode() != 200) Files.deleteIfExists(tmp);
        Files.move(body(url, response), target, StandardCopyOption.REPLACE_EXISTING);
    }

    private static <T> T body(String url, HttpResponse<T> response) throws IOException {
        if (response.statusCode() != 200) throw new IOException("GET " + url + " -> HTTP " + response.statusCode());
        return response.body();
    }
}
