package dk.renner.vault.orders;

import java.time.LocalDateTime;
import java.util.List;

/** One row of a Cardmarket order export, already split into lines. Seller name/address are dropped on purpose. */
public record ParsedOrder(
        String orderId,
        String sellerUsername,
        String sellerCountry,
        LocalDateTime purchasedAt,
        int articleCount,
        long merchandiseCents,
        long shippingCents,
        long feeCents,
        long totalCents,
        String currency,
        List<ParsedLine> lines
) {}
