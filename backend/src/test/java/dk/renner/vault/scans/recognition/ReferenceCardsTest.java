package dk.renner.vault.scans.recognition;

import dk.renner.vault.AppTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenceCardsTest extends AppTest {
    @Autowired ReferenceCards cards;

    /** The index was built from the JPEGs; WebP copies of the same pictures match a little worse. */
    @Test
    void theScannerComparesWithTheJpegsNotTheWebpOnesTheAppShows() {
        String id = "eeeeeeee-0000-0000-0000-000000000001", back = ReferenceCards.backKey(id);
        jdbc.sql("""
                INSERT INTO scryfall_card (id, name, set_code, set_name, collector_number, digital,
                    image_normal, image_back, image_jpeg, image_back_jpeg)
                VALUES (?, 'Two-faced', 'tst', 'Test Set', '1', 0,
                     'front.webp', 'back.webp', 'front.jpg', 'back.jpg')""").param(id).update();

        var found = cards.find(List.of(id, back));

        assertThat(found.get(id).imageNormal()).isEqualTo("front.jpg");
        assertThat(found.get(back).imageNormal()).isEqualTo("back.jpg");
        assertThat(cards.indexOrder()).contains(new ReferenceCards.Todo(id, "front.jpg"), new ReferenceCards.Todo(back, "back.jpg"));
    }
}
