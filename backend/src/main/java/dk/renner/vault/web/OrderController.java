package dk.renner.vault.web;

import dk.renner.vault.orders.OrderRepository;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/orders")
public class OrderController {
    private final OrderRepository orders;

    public OrderController(OrderRepository orders) {
        this.orders = orders;
    }

    @GetMapping
    public List<OrderRepository.OrderSummary> list() {
        return orders.list();
    }

    public record OrderDetail(OrderRepository.OrderSummary order, List<OrderRepository.LineView> lines) {}

    @GetMapping("/{orderId}")
    public ResponseEntity<OrderDetail> order(@PathVariable String orderId) {
        return orders.find(orderId).map(o -> ResponseEntity.ok(new OrderDetail(o, orders.lines(orderId))))
                .orElse(ResponseEntity.notFound().build());
    }

    /** {@code status} null puts the order's cards back in the collection. */
    public record StatusRequest(OrderRepository.Status status, String note) {}

    @PutMapping("/{orderId}/status")
    public ResponseEntity<OrderDetail> setStatus(@PathVariable String orderId, @RequestBody StatusRequest req) {
        if (!orders.setStatus(orderId, req.status(), req.note() == null || req.note().isBlank() ? null : req.note().trim())) {
            return ResponseEntity.notFound().build();
        }
        return order(orderId);
    }

    @GetMapping("/{orderId}/lines")
    public List<OrderRepository.LineView> lines(@PathVariable String orderId) {
        return orders.lines(orderId);
    }
}
