package dk.renner.vault.scans.recognition;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EmbeddingIndexTest {
    static final String A = "00000000-0000-0000-0000-00000000000a";
    static final String B = "00000000-0000-0000-0000-00000000000b";
    static final String C = "00000000-0000-0000-0000-00000000000c";

    static float[] unit(int hot) {
        float[] v = new float[CardEmbedder.DIM];
        v[hot] = 1;
        return v;
    }

    @Test
    void findsNearestAndSurvivesARestartWithAHalfWrittenRecord(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("index.bin");
        var index = new EmbeddingIndex(file);
        index.add(List.of(A, B), new float[][]{unit(0), unit(1)});
        index.add(List.of(B, C), new float[][]{unit(1), unit(2)}); // B again is ignored
        assertThat(index.size()).isEqualTo(3);

        float[] q = unit(1);
        q[2] = 0.5f;
        assertThat(index.nearest(q, 2)).extracting(EmbeddingIndex.Hit::printingId).containsExactly(B, C);

        // the backend stopped while writing: a partial record at the end is dropped, the rest kept
        Files.write(file, new byte[100], StandardOpenOption.APPEND);
        var reopened = new EmbeddingIndex(file);
        assertThat(reopened.size()).isEqualTo(3);
        assertThat(reopened.contains(C)).isTrue();
        assertThat(Files.size(file)).isEqualTo(3L * EmbeddingIndex.RECORD);
        reopened.add(List.of("00000000-0000-0000-0000-00000000000d"), new float[][]{unit(3)});
        assertThat(new EmbeddingIndex(file).nearest(unit(3), 1).getFirst().printingId()).endsWith("d");
    }
}
