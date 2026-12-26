package lab.m07;

import java.util.List;
import java.util.Map;
import lab.Db;
import lab.Remote;
import lab.Reply;
import lab.Trace;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

/** The same order page as three functions in one app, or as three services called over HTTP. */
@RestController
class Split {
    private static final ParameterizedTypeReference<List<Map<String, Object>>> ROWS = new ParameterizedTypeReference<>() {};
    private final Db db;
    private final Reply reply;
    private final RestClient services;

    Split(Db db, Reply reply, Remote remote) { this.db = db; this.reply = reply; this.services = remote.client(null); }

    @GetMapping("/api/m07/page/{id}")
    ResponseEntity<byte[]> page(@PathVariable long id, @RequestParam(defaultValue = "inside") String mode) {
        boolean split = mode.equals("split");
        var order = split ? ask("order", "" + id) : order(id);
        var items = split ? ask("items", "" + id) : items(id);
        String ids = String.join(",", items.stream().map(i -> "" + i.get("productId")).toList());
        var products = split ? ask("products", ids) : products(ids);
        return reply.json(Map.of("order", order.getFirst(), "items", items, "products", products));
    }

    /** What each service does on its own side: the same function, behind HTTP. */
    @GetMapping("/api/m07/parts/{part}")
    List<Map<String, Object>> part(@PathVariable String part, @RequestParam String of) {
        return switch (part) {
            case "order" -> order(Long.parseLong(of));
            case "items" -> items(Long.parseLong(of));
            default -> products(of);
        };
    }

    private List<Map<String, Object>> ask(String part, String of) {
        long t0 = System.nanoTime();
        try {
            return services.get().uri("/api/m07/parts/{p}?of={of}", part, of).retrieve().body(ROWS);
        } finally { Trace.current().remoteNanos += System.nanoTime() - t0; }
    }

    private List<Map<String, Object>> order(long id) {
        return db.withConnection(c -> Db.query(c, "SELECT id, customer_id, status FROM orders WHERE id = ?",
                rs -> Map.of("id", rs.getLong(1), "customerId", rs.getLong(2), "status", rs.getString(3)), id));
    }
    private List<Map<String, Object>> items(long id) {
        return db.withConnection(c -> Db.query(c, "SELECT product_id, quantity, price FROM order_items WHERE order_id = ?",
                rs -> Map.of("productId", rs.getLong(1), "quantity", rs.getInt(2), "price", rs.getBigDecimal(3)), id));
    }
    private List<Map<String, Object>> products(String ids) {
        return db.withConnection(c -> Db.query(c, "SELECT id, name FROM products WHERE id = ANY (string_to_array(?, ',')::bigint[])",
                rs -> Map.of("id", rs.getLong(1), "name", rs.getString(2)), ids));
    }
}
