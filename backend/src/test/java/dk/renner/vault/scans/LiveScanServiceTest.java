package dk.renner.vault.scans;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LiveScanServiceTest {
    @Test
    void readsTheGuideOrIgnoresNonsense() {
        var g = LiveScanService.parseGuide("0.1, 0.2, 0.6, 0.7");
        assertThat(g).isNotNull();
        assertThat(g.w()).isEqualTo(0.6);
        assertThat(LiveScanService.parseGuide(null)).isNull();
        assertThat(LiveScanService.parseGuide("1,2")).isNull();
        assertThat(LiveScanService.parseGuide("0,0,0,0")).isNull();
        assertThat(LiveScanService.parseGuide("a,b,c,d")).isNull();
    }
}
