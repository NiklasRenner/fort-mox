package dk.renner.vault;

import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URISyntaxException;
import java.nio.file.Path;

/** Base for tests that run the whole app on a throwaway data folder, without downloading anything. */
@SpringBootTest
// closes the database when the class is done, so JUnit can delete its temp data dir (Windows keeps open files)
@DirtiesContext
@AutoConfigureMockMvc
public abstract class AppTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @TempDir
    protected static Path dataDir;

    @DynamicPropertySource
    static void throwawayData(DynamicPropertyRegistry r) {
        r.add("vault.data-dir", () -> dataDir.toString());
        r.add("vault.inbox-dir", () -> dataDir.resolve("inbox").toString());
        r.add("vault.auto-download", () -> "false");
    }

    @Autowired protected MockMvc mvc;
    @Autowired protected JdbcClient jdbc;

    /** A file from src/test/resources/fixtures. */
    protected static Path fixture(String name) {
        try {
            return Path.of(AppTest.class.getResource("/fixtures/" + name).toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    protected static String json(Object value) {
        return JSON.writeValueAsString(value);
    }

    /** Sends {@code body} as the request's JSON. */
    protected static MockHttpServletRequestBuilder withJson(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    /** The JSON a request answers with. */
    protected JsonNode read(RequestBuilder request) throws Exception {
        return JSON.readTree(mvc.perform(request).andReturn().getResponse().getContentAsString());
    }
}
