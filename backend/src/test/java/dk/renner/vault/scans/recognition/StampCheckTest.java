package dk.renner.vault.scans.recognition;

import dk.renner.vault.scans.recognition.StampCheck.Answer;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class StampCheckTest {
    static StampCheck.Seen decide(Double... leads) {
        return StampCheck.decide(Arrays.asList(leads));
    }

    @Test
    void everyStampMustBeRuledOutToTakeTheRegularCard() {
        assertThat(decide(0.03, 0.4).answer()).isEqualTo(Answer.NO_STAMP);
        assertThat(decide(0.4, 0.02).answer()).isEqualTo(Answer.UNSURE);
        assertThat(decide(0.4, null).answer()).isEqualTo(Answer.UNSURE);
        assertThat(decide(-0.09).answer()).isEqualTo(Answer.UNSURE);
    }

    @Test
    void theClearestStampWins() {
        assertThat(decide(-0.1)).isEqualTo(new StampCheck.Seen(Answer.STAMP, 0));
        assertThat(decide(-0.2, null, -0.3)).isEqualTo(new StampCheck.Seen(Answer.STAMP, 2));
    }
}
