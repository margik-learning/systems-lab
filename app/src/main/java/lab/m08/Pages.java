package lab.m08;

import java.util.LinkedHashMap;
import java.util.Map;
import lab.Orders;
import lab.Reply;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientException;

/** The order page with a stock line on it. The stock line comes from another team's service. */
@RestController
class Pages {
    private final Orders orders;
    private final StockCalls stock;
    private final Reply reply;

    Pages(Orders orders, StockCalls stock, Reply reply) { this.orders = orders; this.stock = stock; this.reply = reply; }

    /** guard: none, timeout, retry, backoff, budget, limit, breaker, both. onFail: error or hide. */
    @GetMapping("/api/m08/orders/{id}")
    ResponseEntity<byte[]> page(@PathVariable long id, @RequestParam(defaultValue = "none") String guard,
                                @RequestParam(defaultValue = "300") int timeoutMs,
                                @RequestParam(defaultValue = "error") String onFail) {
        var body = new LinkedHashMap<String, Object>();
        body.put("order", orders.one(id));
        try {
            body.put("stock", stock.ask(id, guard, timeoutMs));
        } catch (RestClientException | Breaker.Refused e) {
            if (!onFail.equals("hide")) return ResponseEntity.status(503).build();
            body.put("stock", "not available right now");
        }
        return reply.json(body);
    }

    /** Only the stock line, passed on. Stands for a service in the middle of a chain. */
    @GetMapping("/api/m08/stock/{id}")
    ResponseEntity<byte[]> middle(@PathVariable long id, @RequestParam(defaultValue = "none") String guard,
                                  @RequestParam(defaultValue = "300") int timeoutMs) {
        try {
            return reply.json(Map.of("stock", stock.ask(id, guard, timeoutMs)));
        } catch (RestClientException | Breaker.Refused e) {
            return ResponseEntity.status(503).build();
        }
    }

    @PostMapping("/api/m08/breaker/reset")
    String reset() { stock.breaker.reset(); return "closed\n"; }
}
