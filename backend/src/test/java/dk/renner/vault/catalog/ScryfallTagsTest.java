package dk.renner.vault.catalog;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScryfallTagsTest {

    @Test
    void readsLabelLines() {
        var labels = ScryfallTags.parseLabels("""
                # comment
                removal = removal
                token-maker = repeatable-token-generator army-in-a-can   # two tags

                """);
        assertThat(labels).containsExactly(
                new ScryfallTags.Label("removal", List.of("removal")),
                new ScryfallTags.Label("token-maker", List.of("repeatable-token-generator", "army-in-a-can")));
        assertThatThrownBy(() -> ScryfallTags.parseLabels("removal")).hasMessageContaining("card-tags.txt");
    }

    @Test
    void shippedListIsValidAndHasNoDuplicateLabels() throws Exception {
        String text = new ClassPathResource("card-tags.txt").getContentAsString(StandardCharsets.UTF_8);
        var labels = ScryfallTags.parseLabels(text);
        assertThat(labels).hasSizeGreaterThan(20);
        assertThat(new HashSet<>(labels.stream().map(ScryfallTags.Label::name).toList())).hasSameSizeAs(labels);
        // labels are what people type after f:, so no spaces or capitals
        assertThat(labels).allSatisfy(l -> assertThat(l.name()).matches("[a-z0-9-]+"));
    }

    @Test
    void readsTheBulkFileWithChildTagsAndAliases() {
        var tags = new ScryfallTags(null, null, null, null, null);
        var read = tags.readTags(Stream.of(
                """
                {"object":"tag","id":"r","slug":"removal","label":"removal","type":"oracle","child_ids":["rc"],"taggings":[]}""",
                """
                {"object":"tag","id":"rc","slug":"removal-creature","label":"removal-creature","type":"oracle","parent_ids":["r"],"child_ids":[],"taggings":[{"oracle_id":"bolt","weight":"strong"}]}""",
                """
                {"object":"tag","id":"mb","slug":"multiple-bodies","label":"multiple bodies","type":"oracle","aliases":["army in a can"],"taggings":[{"oracle_id":"raise-the-alarm"}]}""",
                """
                {"object":"tag","id":"art","slug":"removal","label":"removal","type":"illustration","taggings":[{"illustration_id":"x"}]}""",
                ""));
        assertThat(read).hasSize(3);  // the art tag is skipped
        var byLabel = tags.resolve(read);
        assertThat(byLabel.get("removal")).containsExactly("bolt");           // through its child tag
        assertThat(byLabel.get("creature-removal")).containsExactly("bolt");
        assertThat(byLabel.get("token-maker")).containsExactly("raise-the-alarm");  // by alias
        assertThat(byLabel.get("ramp")).isEmpty();                            // not in this file
    }
}
