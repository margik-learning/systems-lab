package lab.m07;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import lab.Db;
import lab.Orders;
import lab.Trace;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

/** Answers kept for `ttl` seconds: nowhere (none), in this copy's memory (local), or in Redis (redis). */
@RestController
class Cached {
    private record Entry(byte[] value, long expires) {}
    private final Map<String, Entry> local = new ConcurrentHashMap<>();
    private final AtomicLong hits = new AtomicLong(), misses = new AtomicLong();
    private final Orders orders;
    private final Db db;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final String copy;

    Cached(Orders orders, Db db, StringRedisTemplate redis, ObjectMapper json, @Value("${COPY:one}") String copy) {
        this.orders = orders; this.db = db; this.redis = redis; this.json = json; this.copy = copy;
    }

    @GetMapping("/api/m07/history/{customer}")
    ResponseEntity<byte[]> history(@PathVariable long customer, @RequestParam(defaultValue = "none") String cache,
                                   @RequestParam(defaultValue = "60") int ttl) {
        return answer(remember(cache, "history:" + customer, ttl, () -> orders.forCustomerJoin(customer)));
    }

    @GetMapping("/api/m07/report")
    ResponseEntity<byte[]> report(@RequestParam(defaultValue = "none") String cache, @RequestParam(defaultValue = "60") int ttl) {
        return answer(remember(cache, "report", ttl, orders::topProducts));
    }

    @GetMapping("/api/m07/price/{id}")
    ResponseEntity<byte[]> price(@PathVariable long id, @RequestParam(defaultValue = "none") String cache,
                                 @RequestParam(defaultValue = "60") int ttl) {
        return answer(remember(cache, "price:" + id, ttl, () -> db.withConnection(c -> Db.query(c,
                "SELECT price FROM m07_prices WHERE product_id = ?", rs -> rs.getBigDecimal(1), id).getFirst())));
    }

    /** evict=true also removes the remembered answer: from this copy's memory and from Redis. */
    @PostMapping("/api/m07/price/{id}")
    ResponseEntity<byte[]> change(@PathVariable long id, @RequestParam BigDecimal value,
                                  @RequestParam(defaultValue = "false") boolean evict) {
        db.withConnection(c -> Db.query(c, "UPDATE m07_prices SET price = ? WHERE product_id = ? RETURNING price",
                rs -> rs.getBigDecimal(1), value, id));
        if (evict) { local.remove("price:" + id); redis.delete("m07:price:" + id); }
        return answer(json.writeValueAsBytes(value));
    }

    @GetMapping("/api/m07/cache")
    Map<String, Object> stats() {
        System.gc();
        long heap = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
        return Map.of("copy", copy, "hits", hits.get(), "misses", misses.get(), "entries", local.size(),
                "valueBytes", local.values().stream().mapToLong(e -> e.value.length).sum(), "heapUsedMb", heap >> 20);
    }

    @DeleteMapping("/api/m07/cache")
    void clear() {
        local.clear(); hits.set(0); misses.set(0);
        var keys = redis.keys("m07:*");
        if (!keys.isEmpty()) redis.delete(keys);
    }

    private byte[] remember(String where, String key, int ttl, Supplier<Object> work) {
        byte[] found = switch (where) {
            case "local" -> {
                Entry e = local.get(key);
                yield e != null && e.expires > System.nanoTime() ? e.value : null;
            }
            case "redis" -> {
                long t0 = System.nanoTime();
                String s = redis.opsForValue().get("m07:" + key);
                Trace.current().remoteNanos += System.nanoTime() - t0;
                yield s == null ? null : s.getBytes(StandardCharsets.UTF_8);
            }
            default -> null;
        };
        if (found != null) { hits.incrementAndGet(); return found; }
        misses.incrementAndGet();
        byte[] made = json.writeValueAsBytes(work.get());
        if (where.equals("local")) local.put(key, new Entry(made, System.nanoTime() + ttl * 1_000_000_000L));
        if (where.equals("redis")) redis.opsForValue().set("m07:" + key, new String(made, StandardCharsets.UTF_8), Duration.ofSeconds(ttl));
        return made;
    }

    private ResponseEntity<byte[]> answer(byte[] body) {
        Trace.current().bytesOut = body.length;
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).header("X-Copy", copy)
                .header("Server-Timing", Trace.current().header()).body(body);
    }
}
