package dk.renner.vault.orders;

import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class OrderCsvParserTest {

    @Test
    void parsesOrdersAndLines() throws Exception {
        try (var reader = new InputStreamReader(getClass().getResourceAsStream("/fixtures/orders-a.csv"), StandardCharsets.UTF_8)) {
            var orders = OrderCsvParser.parse(reader);
            assertThat(orders).hasSize(2);

            var first = orders.getFirst();
            assertThat(first.orderId()).isEqualTo("1000000001");
            assertThat(first.sellerUsername()).isEqualTo("TestSellerOne");
            assertThat(first.sellerCountry()).isEqualTo("Germany");
            assertThat(first.totalCents()).isEqualTo(1532);
            assertThat(first.shippingCents()).isEqualTo(285);
            assertThat(first.lines()).hasSize(2);
            assertThat(first.lines().get(0).idProduct()).isEqualTo(5001);
            assertThat(first.lines().get(0).quantity()).isEqualTo(2);
            assertThat(first.lines().get(1).idProduct()).isEqualTo(5002);
            assertThat(first.lines().get(1).foil()).isTrue();

            var second = orders.get(1);
            assertThat(second.feeCents()).isEqualTo(10);
            assertThat(second.lines().get(1).kind()).isEqualTo(ParsedLine.Kind.OTHER);
        }
    }

    @Test
    void neverKeepsSellerAddress() {
        // ParsedOrder has no name/street/city fields on purpose; this guards against someone adding them.
        assertThat(ParsedOrder.class.getRecordComponents())
                .extracting(RecordComponent::getName)
                .doesNotContain("name", "street", "city", "sellerName");
    }
}
