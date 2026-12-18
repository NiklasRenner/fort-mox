package dk.renner.vault.shared;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MoneyTest {
    @Test
    void parsesCardmarketAmounts() {
        assertThat(Money.parseCents("12,47")).isEqualTo(1247);
        assertThat(Money.parseCents("0,05 EUR")).isEqualTo(5);
        assertThat(Money.parseCents("1.234,50")).isEqualTo(123450);
        assertThat(Money.parseCents("")).isZero();
    }
}
