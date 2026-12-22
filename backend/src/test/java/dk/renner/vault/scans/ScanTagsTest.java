package dk.renner.vault.scans;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScanTagsTest {
    @Test
    void extensionFromTypeThenName() {
        assertThat(ScanTags.extension("image/jpeg", "x.png")).isEqualTo("jpg");
        assertThat(ScanTags.extension("image/heic", null)).isEqualTo("heic");
        assertThat(ScanTags.extension("image/x-weird", "IMG_1.JPEG")).isEqualTo("jpg");
        assertThat(ScanTags.extension("image/x-weird", "../../evil")).isEqualTo("img");
        assertThat(ScanTags.extension(null, "a.b/c")).isEqualTo("img");
    }

    @Test
    void scannedCardsAreNormalUnlessThePrintingIsNot() {
        assertThat(ScanTags.defaultFinish("nonfoil,foil")).isEqualTo("nonfoil");
        assertThat(ScanTags.defaultFinish(null)).isEqualTo("nonfoil");
        assertThat(ScanTags.defaultFinish("foil")).isEqualTo("foil");
        assertThat(ScanTags.defaultFinish("foil,etched")).isEqualTo("foil");
        assertThat(ScanTags.defaultFinish("etched")).isEqualTo("etched");
    }

    @Test
    void cleansValues() {
        var t = ScanTags.clean(null, " ", "ETCHED", null, " lamp ", "");
        assertThat(t.printingId()).isNull();
        assertThat(t.finish()).isEqualTo("etched");
        assertThat(t.lighting()).isEqualTo("lamp");
        assertThat(t.notes()).isNull();
        assertThatThrownBy(() -> ScanTags.clean(null, null, "gold", null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
