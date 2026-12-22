package dk.renner.vault.shared;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HttpTest {
    @Test
    void saysWhichAppAndVersionItIs() {
        assertThat(Http.USER_AGENT).matches("FortMox/\\d+\\.\\d+.* \\(.+\\)");
    }
}
