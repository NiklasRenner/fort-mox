package dk.renner.vault.ingest;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class FileSnifferTest {
    private static FileKind detect(String s) {
        return FileSniffer.detect(s.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void detectsByContent() {
        assertThat(detect("OrderID;Username;Name")).isEqualTo(FileKind.ORDER_CSV);
        assertThat(detect("﻿OrderID;Username")).isEqualTo(FileKind.ORDER_CSV);
        assertThat(detect("{\"version\":1,\"createdAt\":\"x\",\"priceGuides\":[")).isEqualTo(FileKind.PRICE_GUIDE);
        assertThat(detect("{\"version\":1,\"createdAt\":\"x\",\"products\":[")).isEqualTo(FileKind.PRODUCT_CATALOG);
        assertThat(detect("hello")).isEqualTo(FileKind.UNKNOWN);
    }
}
